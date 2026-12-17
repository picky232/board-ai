package com.jungle.board.agent;

import com.jungle.board.agent.BoardMcpClient.ToolCall;
import com.jungle.board.agent.WriteCheckService.Report;
import com.jungle.board.rag.GeminiChatClient;
import com.jungle.board.rag.GeminiUnavailableException;
import com.jungle.board.rag.PromptFence;
import com.jungle.board.rag.QuestionGuard;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * POST /api/agent/run 의 본체: 요청 분류 → 도구 실행 → 결과.
 * 분류는 싼 것부터 코드가 먼저 한다. 제목·본문이 오면 작성 점검(고정 순서), QuestionGuard에 걸리면 범위 밖(모델 호출 없음),
 * 나머지는 fast 모델 1회로 유형과 인자를 함께 정하고(classify), 그 유형의 도구 하나를 불러 도구가 만든 답을 그대로 쓴다.
 * 단어 규칙(RuleRouter)은 말투가 바뀌면 놓쳐서 분류 모델이 실패할 때만 대신 쓴다.
 * 여러 유형이 섞인 요청(MIXED)만 모델에게 매 차례 "다음 행동"(도구 하나 또는 답)을 JSON으로 받는 루프로 간다. 첫 응답의 type이 요청 유형이 된다.
 * 루프 안전장치: 모델 차례 최대 MAX_TURNS번(도구는 최대 MAX_TURNS-1번, 마지막 차례는 답만), 같은 도구·같은 인자는 다시 부르지 않고 멈춘다.
 * 도구 결과는 게시판 사용자가 쓴 글이라 랜덤 태그 울타리(PromptFence)로 감싸 프롬프트에 넣는다(간접 프롬프트 인젝션 방어).
 */
@Service
public class AgentService {

	private static final Logger log = LoggerFactory.getLogger(AgentService.class);
	private static final JsonMapper JSON = JsonMapper.builder().build();
	static final int MAX_TURNS = 4;
	private static final int RESULT_MAX = 3000; // 도구 결과 하나를 프롬프트에 넣는 길이
	private static final int INPUT_MAX = 2000; // 실행 로그에 남기는 요청 원문 길이
	private static final ZoneId KST = ZoneId.of("Asia/Seoul");

	public enum Type {
		WRITE_CHECK, SEARCH, COMMENTS, READ, QUESTION, WRITE_HELP, OUT_OF_SCOPE
	}

	/**
	 * ROUTED: 규칙으로 분류해 도구 하나로 끝냄, DONE: 루프에서 모델이 스스로 답함, REPEATED: 같은 도구·인자 반복이라 멈춤,
	 * MAX_STEPS: 루프 차례를 다 씀, BLOCKED: 가드가 막음
	 */
	public enum Stop {
		ROUTED, DONE, REPEATED, MAX_STEPS, BLOCKED, AI_UNAVAILABLE
	}

	private static final Pattern TIME_WORDS = Pattern.compile("오늘|어제|그제|이번|지난|최근|요즘|작년|올해|\\d+\\s*(일|주|달|개월|월|년)|\\d{4}-\\d{1,2}");
	private static final Pattern COUNT_WORDS = Pattern.compile("\\d+\\s*(개|건|편)");

	private static final String CLASSIFY_PROMPT = """
			게시판 도우미에 온 요청의 유형을 하나 고르고, 그 유형에 필요한 칸만 채운다. 나머지 칸은 비운다.
			- READ: 특정 글 하나의 내용·요약을 원함 ("3번 거 뭔 내용이야?"). postId에 글 번호.
			- SEARCH: 조건에 맞는 글 목록을 원함. 검색 칸은 요청에 나온 조건만:
			  keyword는 글에 그대로 나올 단어 하나, author는 "OO가 쓴 글"처럼 글쓴이를 말했을 때 그 닉네임만('님'은 빼고, keyword에는 넣지 않는다),
			  tags는 "OS 태그"처럼 태그라고 말한 것만, from·to는 "이번 주" 같은 기간을 오늘 기준 yyyy-MM-dd로, limit은 개수를 말했을 때만.
			- COMMENTS: 댓글을 찾음 ("OO가 댓글에 뭐 적었어?", "댓글에 캐시 얘기한 거"). author는 댓글 쓴 사람 닉네임, keyword는 댓글에 나올 단어.
			- WRITE_HELP: 자기가 쓸 글의 제목·구성·초안·태그를 도와 달라고 함 ("회고 뭐부터 써야 해?").
			- QUESTION: 개발 지식 질문과 그 밖의 모든 것.
			- MIXED: 위 유형 둘 이상을 한 번에 요청함 ("1번 글 요약하고 비슷한 글도 찾아줘").
			""";

	private static final String SEARCH_ARGS_PROMPT = """
			사용자 요청에서 게시판 글 검색 조건만 뽑는다. 요청에 나온 조건만 채우고 나머지 칸은 비운다.
			- keyword: 글 제목·본문에 그대로 나올 단어 하나 (예: "스레드 얘기하는 글" → "스레드")
			- author: "OO가 쓴 글"처럼 글쓴이를 말했을 때 그 닉네임만 ('님'은 뺀다)
			- tags: "OS 태그"처럼 태그라고 말한 것만
			- from, to: "이번 주", "어제" 같은 기간을 오늘 날짜 기준 yyyy-MM-dd로
			- limit: 개수를 말했을 때만
			""";

	/** data: 규칙 분류(ROUTED)일 때 도구가 돌려준 JSON 원본. 화면이 유형별로 목록·카드를 그리는 데 쓴다. */
	public record Result(Long runId, Type type, String answer, Report check, JsonNode data, List<AgentStep> steps,
			List<String> toolsUsed, Stop stopReason, int modelCalls, long millis) {
	}

	private final BoardMcpClient mcp;
	private final WriteCheckService writeCheck;
	private final GeminiChatClient gemini;
	private final JdbcClient jdbc;

	AgentService(BoardMcpClient mcp, WriteCheckService writeCheck, GeminiChatClient gemini, JdbcClient jdbc) {
		this.mcp = mcp;
		this.writeCheck = writeCheck;
		this.gemini = gemini;
		this.jdbc = jdbc;
	}

	/** title·body가 있으면 작성 점검, 없으면 message로 루프를 돈다. 입력 검사(길이·빈 값)는 컨트롤러가 한다. */
	public Result run(String message, String title, String body) {
		long start = System.nanoTime();
		List<AgentStep> steps = new ArrayList<>();
		if (title != null && body != null) {
			Report report = writeCheck.check(title, body, steps);
			return finish(Type.WRITE_CHECK.name(), "제목: " + title + "\n\n" + body, verdictText(report.verdict()),
					report, steps, Stop.DONE, 0, null, start);
		}
		Optional<QuestionGuard.Kind> blocked = QuestionGuard.check(message);
		if (blocked.isPresent()) {
			return finish(Type.OUT_OF_SCOPE.name(), message, blocked.get().reply(false), null, steps, Stop.BLOCKED, 0,
					null, start);
		}
		Classified classified = classify(message);
		return classified.route() != null ? routed(classified.route(), message, steps, start, classified.modelCalls())
				: loop(message, steps, start, classified.modelCalls());
	}

	/** route가 null이면 여러 유형이 섞여 루프로 보낸다. */
	private record Classified(RuleRouter.Route route, int modelCalls) {
	}

	/** fast 모델 1회로 유형과 그 유형의 인자를 함께 받는다. 모델이 안 되면(키 없음·한도·장애) 단어 규칙으로 대신 정한다. */
	private Classified classify(String message) {
		List<Tool> tools = tools();
		Tool search = tools.stream().filter(t -> t.name().equals("search_posts")).findFirst().orElseThrow();
		Map<String, Object> properties = new LinkedHashMap<>();
		properties.put("type", Map.of("type", "string", "enum", List.of("READ", "SEARCH", "COMMENTS", "WRITE_HELP", "QUESTION", "MIXED")));
		properties.put("postId", Map.of("type", "integer"));
		properties.putAll(slimAll(params(search)));
		JsonNode decision;
		try {
			decision = gemini.generateJsonFast(CLASSIFY_PROMPT,
					"오늘 날짜(한국 시간): " + LocalDate.now(KST) + "\n\n사용자 요청:\n" + message, 512,
					Map.of("type", "object", "properties", properties, "required", List.of("type")));
		}
		catch (GeminiUnavailableException ex) {
			log.warn("분류 모델 실패, 단어 규칙으로 분류: {}", ex.getMessage());
			return new Classified(RuleRouter.route(message).orElse(null), 0);
		}
		JsonNode postId = decision.path("postId");
		RuleRouter.Route route = switch (decision.path("type").asString("")) {
			case "MIXED" -> null;
			case "READ" -> postId.isNumber() && postId.asLong() > 0
					? new RuleRouter.Route(Type.READ, "summarize_thread", Map.of("postId", postId.asLong()))
					: question(message); // 글 번호 없이 "그 글"이라고 하면 어느 글인지 몰라 질문으로 답한다
			case "SEARCH" -> {
				Map<String, Object> args = args("search_posts", decision, tools);
				dropUnasked(args, message);
				yield new RuleRouter.Route(Type.SEARCH, "search_posts", args);
			}
			case "COMMENTS" -> {
				Map<String, Object> args = args("search_comments", decision, tools);
				dropUnasked(args, message);
				yield new RuleRouter.Route(Type.COMMENTS, "search_comments", args);
			}
			case "WRITE_HELP" -> new RuleRouter.Route(Type.WRITE_HELP, "create_post_draft", Map.of("idea", message));
			default -> question(message);
		};
		return new Classified(route, 1);
	}

	private static RuleRouter.Route question(String message) {
		return new RuleRouter.Route(Type.QUESTION, "ask_board", Map.of("question", message));
	}

	/**
	 * 모델이 프롬프트("말한 조건만")를 어기고 기간·개수를 채운다(2026-12-16: 오늘 날짜로 채워 0건). 요청에 단서가 없으면 버린다.
	 * 글쓴이는 요청에 그 닉네임이 그대로 있을 때만 쓴다(지어낸 이름으로 0건이 되지 않게). 닉네임을 keyword에도 넣으면 본문에서 찾게 되어 뺀다.
	 */
	static void dropUnasked(Map<String, Object> args, String message) {
		if (args.get("author") instanceof String author) {
			String name = author.strip().replaceFirst("님$", "");
			if (name.isEmpty() || !message.replace(" ", "").contains(name.replace(" ", ""))) {
				args.remove("author");
			}
			else {
				args.put("author", name);
				if (args.get("keyword") instanceof String keyword && keyword.strip().replaceFirst("님$", "").equals(name)) {
					args.remove("keyword");
				}
			}
		}
		if (!TIME_WORDS.matcher(message).find()) {
			args.remove("from");
			args.remove("to");
		}
		if (!COUNT_WORDS.matcher(message).find()) {
			args.remove("limit");
		}
	}

	/** 정한 유형의 도구 하나를 부르고, 도구가 만든 답을 그대로 쓴다. 답을 다시 쓰는 모델 호출이 없다. */
	private Result routed(RuleRouter.Route route, String message, List<AgentStep> steps, long start, int modelCalls) {
		String tool = route.tool();
		Map<String, Object> args = route.args();
		if (tool == null) { // 단어 규칙으로 분류한 찾기: 키워드·태그·기간은 규칙으로 못 뽑아서 모델이 인자만 뽑는다.
			tool = "search_posts";
			List<Tool> tools = tools();
			Tool search = tools.stream().filter(t -> t.name().equals("search_posts")).findFirst().orElseThrow();
			try {
				JsonNode extracted = gemini.generateJson(SEARCH_ARGS_PROMPT,
						"오늘 날짜(한국 시간): " + LocalDate.now(KST) + "\n\n사용자 요청:\n" + message, 512,
						Map.of("type", "object", "properties", slimAll(params(search))));
				modelCalls++;
				args = args(tool, extracted, tools);
				dropUnasked(args, message);
			}
			catch (GeminiUnavailableException ex) {
				save(route.type().name(), message, null, steps, Stop.AI_UNAVAILABLE, modelCalls, ex.getMessage(), start);
				throw ex;
			}
		}
		ToolCall call = mcp.call(tool, args);
		steps.add(AgentStep.of(call));
		String answer = call.ok() ? answerFrom(route.type(), call.text(), args) : ToolFailure.message(tool, call.text());
		Result result = finish(route.type().name(), message, answer, null, steps, Stop.ROUTED, modelCalls, null, start);
		return new Result(result.runId(), result.type(), answer, null, call.ok() ? parse(call.text()) : null, steps,
				result.toolsUsed(), Stop.ROUTED, modelCalls, result.millis());
	}

	/** 찾기 답의 첫 문장. 작성자로 찾았으면 "OO님이 쓴 글은 N개예요."처럼 질문에 바로 답한다. */
	static String searchLead(Map<String, Object> args, int count) {
		Object author = args == null ? null : args.get("author");
		if (author instanceof String name && !name.isBlank()) {
			return name.strip() + "님이 쓴 글은 " + count + "개예요.";
		}
		return "조건에 맞는 글 " + count + "개를 찾았어요.";
	}

	/** 본문 일부를 한 줄로: 마크다운 기호와 줄바꿈을 걷어 낸다. */
	static String oneLine(String snippet) {
		return snippet.replaceAll("[#*`>|]+", " ").replaceAll("\\s+", " ").strip();
	}

	private static JsonNode parse(String text) {
		try {
			return JSON.readTree(text);
		}
		catch (JacksonException ex) {
			return null;
		}
	}

	/** 도구 결과(JSON)를 사람이 읽을 답으로. 모양이 예상과 다르면 원문을 그대로 준다. */
	static String answerFrom(Type type, String text, Map<String, Object> args) {
		try {
			JsonNode json = JSON.readTree(text);
			String answer = switch (type) {
				case QUESTION -> json.path("answer").asString("");
				case READ -> json.path("summary").asString("");
				case WRITE_HELP -> {
					StringBuilder sb = new StringBuilder("제목 제안: ").append(json.path("title").asString("")).append("\n\n구성:");
					json.path("outline").forEach(line -> sb.append("\n- ").append(line.asString("")));
					sb.append("\n\n태그:");
					json.path("tags").forEach(tag -> sb.append(" #").append(tag.path("name").asString("")));
					yield sb.toString();
				}
				case COMMENTS -> {
					if (json.isEmpty()) {
						yield "조건에 맞는 댓글이 없어요.";
					}
					StringBuilder sb = new StringBuilder("댓글 " + json.size() + "개를 찾았어요.");
					json.forEach(c -> sb.append("\n- [#").append(c.path("postId").asLong()).append("] ")
							.append(c.path("author").asString("")).append(": ").append(c.path("body").asString("")));
					yield sb.toString();
				}
				case SEARCH -> {
					if (json.isEmpty()) {
						yield "조건에 맞는 글이 없어요.";
					}
					StringBuilder sb = new StringBuilder(searchLead(args, json.size()));
					json.forEach(post -> sb.append("\n- [#").append(post.path("id").asLong()).append("] ")
							.append(post.path("title").asString("")).append(": ")
							.append(oneLine(post.path("snippet").asString(""))));
					yield sb.toString();
				}
				default -> "";
			};
			return answer.isBlank() ? text : answer;
		}
		catch (JacksonException ex) {
			return text;
		}
	}

	private List<Tool> tools() {
		try {
			return mcp.tools();
		}
		catch (RuntimeException ex) {
			log.warn("MCP 도구 목록을 못 가져옴: {}", ex.getMessage());
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "도구 서버에 연결하지 못했어요. 잠시 후 다시 시도해 주세요.");
		}
	}

	private Result loop(String message, List<AgentStep> steps, long start, int classifyCalls) {
		List<Tool> tools = tools();
		Map<String, Object> schema = decisionSchema(tools);
		String system = systemPrompt(tools);
		String tag = PromptFence.newTag("도구결과");
		StringBuilder history = new StringBuilder();
		Set<String> called = new HashSet<>();
		Type type = null;
		Stop stop = null;
		String answer = null;
		int modelCalls = classifyCalls;
		try {
			for (int turn = 0; answer == null; turn++) {
				if (turn == MAX_TURNS - 1 && stop == null) {
					stop = Stop.MAX_STEPS;
				}
				boolean answerOnly = stop != null;
				JsonNode decision = gemini.generateJson(system, userPrompt(message, tag, history, answerOnly), 4096, schema);
				modelCalls++;
				if (type == null) {
					type = parseType(decision.path("type").asString(""));
				}
				String tool = decision.path("tool").asString("");
				boolean wantsTool = "CALL_TOOL".equals(decision.path("action").asString(""))
						&& tools.stream().anyMatch(t -> t.name().equals(tool));
				if (answerOnly || !wantsTool) {
					answer = decision.path("answer").asString("").strip();
					break;
				}
				Map<String, Object> args = args(tool, decision, tools);
				String line = "- " + tool + " " + JSON.writeValueAsString(args);
				if (!called.add(tool + normalize(args))) {
					stop = Stop.REPEATED;
					history.append(line).append(": 이미 같은 인자로 불렀다. 다시 부르지 않았다.\n\n");
					continue;
				}
				ToolCall call = mcp.call(tool, args);
				steps.add(AgentStep.of(call));
				history.append(line).append(call.ok() ? " 결과:\n" : " 실패:\n").append(cut(call.text())).append("\n\n");
			}
		}
		catch (GeminiUnavailableException ex) {
			save(type == null ? "UNKNOWN" : type.name(), message, null, steps, Stop.AI_UNAVAILABLE, modelCalls,
					ex.getMessage(), start);
			throw ex;
		}
		if (answer.isEmpty()) {
			answer = "답을 정리하지 못했어요. 아래 사용한 도구 기록을 확인해 주세요.";
		}
		return finish(type.name(), message, answer, null, steps, stop == null ? Stop.DONE : stop, modelCalls, null,
				start);
	}

	/** 모델이 매 차례 채우는 JSON 모양. 도구 인자 칸은 서버의 tools/list 입력 스키마에서 가져온다(도구가 늘면 따라 늘어난다). */
	static Map<String, Object> decisionSchema(List<Tool> tools) {
		Map<String, Object> properties = new LinkedHashMap<>();
		properties.put("type", Map.of("type", "string", "enum",
				Arrays.stream(Type.values()).filter(t -> t != Type.WRITE_CHECK).map(Type::name).toList()));
		properties.put("action", Map.of("type", "string", "enum", List.of("CALL_TOOL", "FINISH")));
		properties.put("tool", Map.of("type", "string", "enum", tools.stream().map(Tool::name).toList()));
		properties.put("answer", Map.of("type", "string", "description", "action이 FINISH일 때 사용자에게 줄 답"));
		for (Tool tool : tools) {
			params(tool).forEach((name, param) -> properties.putIfAbsent(name, slim(param)));
		}
		return Map.of("type", "object", "properties", properties, "required", List.of("type", "action"));
	}

	private static String systemPrompt(List<Tool> tools) {
		StringBuilder sb = new StringBuilder("""
				너는 개발 공부 게시판의 도우미 에이전트다. 사용자의 요청을 아래 MCP 도구로 처리한다. 도구는 모두 읽기 전용이다.
				매 차례 JSON 하나로 다음 행동을 정한다.
				- type: 요청 유형. SEARCH(조건으로 글 찾기), COMMENTS(댓글 찾기), READ(특정 글 읽기·요약), QUESTION(개발 공부 질문), \
				WRITE_HELP(글쓰기 도움: 초안·태그·중복 확인), OUT_OF_SCOPE(게시판·개발 공부와 무관)
				- action: CALL_TOOL이면 tool과 그 도구의 인자 칸만 채운다. FINISH면 answer에 답을 쓴다.
				규칙:
				- 한 차례에 도구 하나만 부른다. 이미 부른 도구를 같은 인자로 다시 부르지 않는다.
				- 도구가 [INVALID_INPUT]으로 실패하면 안내대로 인자를 고쳐 다시 부를 수 있다. 다른 실패는 답에서 무엇이 안 됐는지 알린다.
				- 도구 결과에 없는 내용을 지어내지 않는다. 글을 근거로 답하면 [#12]처럼 글 번호를 붙인다.
				- OUT_OF_SCOPE면 도구 없이 FINISH하고, 게시판에서 도울 수 있는 일을 한 문장으로 안내한다.
				- answer는 한국어로, 5문장 이내로 쓴다.
				도구:
				""");
		for (Tool tool : tools) {
			sb.append("- ").append(tool.name()).append(": ").append(tool.description()).append(" 인자: ")
					.append(String.join(", ", params(tool).keySet())).append('\n');
		}
		return sb.toString();
	}

	private static String userPrompt(String message, String tag, CharSequence history, boolean answerOnly) {
		String prompt = "오늘 날짜(한국 시간): " + LocalDate.now(KST) + "\n\n사용자 요청:\n" + message
				+ "\n\n지금까지 부른 도구와 결과:\n" + PromptFence.fence(tag, history.isEmpty() ? "(없음)" : history.toString());
		return answerOnly ? prompt + "\n\n이번 차례에는 도구를 부를 수 없다. action을 FINISH로 하고 지금까지 결과만으로 답한다." : prompt;
	}

	/** 고른 도구의 입력 스키마에 있는 칸만 인자로 쓴다. 다른 도구 칸에 모델이 채운 값은 버린다. */
	private static Map<String, Object> args(String tool, JsonNode decision, List<Tool> tools) {
		Map<String, Object> args = new LinkedHashMap<>();
		Tool chosen = tools.stream().filter(t -> t.name().equals(tool)).findFirst().orElseThrow();
		for (String name : params(chosen).keySet()) {
			JsonNode value = decision.get(name);
			if (value != null && !value.isNull() && !(value.isString() && value.asString().isBlank())) {
				args.put(name, JSON.treeToValue(value, Object.class));
			}
		}
		return args;
	}

	/** 반복 비교용: 키 순서, 대소문자, 앞뒤 공백, 목록 순서, "1"과 1의 차이를 없앤다. */
	static String normalize(Map<String, Object> args) {
		Map<String, Object> normalized = new TreeMap<>();
		args.forEach((key, value) -> normalized.put(key, value instanceof List<?> list
				? list.stream().map(v -> String.valueOf(v).strip().toLowerCase()).sorted().toList()
				: String.valueOf(value).strip().toLowerCase()));
		return normalized.toString();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> params(Tool tool) {
		Object properties = tool.inputSchema() == null ? null : tool.inputSchema().get("properties");
		return properties instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
	}

	private static Map<String, Object> slimAll(Map<String, Object> params) {
		Map<String, Object> slim = new LinkedHashMap<>();
		params.forEach((name, param) -> slim.put(name, slim(param)));
		return slim;
	}

	/** Gemini 스키마에는 type·items·description만 넘긴다(format 같은 키는 지원이 들쭉날쭉하다). */
	private static Object slim(Object param) {
		if (!(param instanceof Map<?, ?> map)) {
			return Map.of("type", "string");
		}
		Map<String, Object> slim = new LinkedHashMap<>();
		for (String key : List.of("type", "description", "items")) {
			if (map.get(key) != null) {
				slim.put(key, "items".equals(key) ? slim(map.get(key)) : map.get(key));
			}
		}
		return slim;
	}

	private static Type parseType(String value) {
		try {
			Type type = Type.valueOf(value);
			return type == Type.WRITE_CHECK ? Type.WRITE_HELP : type;
		}
		catch (IllegalArgumentException ex) {
			return Type.QUESTION;
		}
	}

	private static String verdictText(String verdict) {
		return switch (verdict == null ? "" : verdict) {
			case "DUPLICATE_SUSPECTED" -> "거의 같은 내용의 글이 이미 있어요. 아래 글을 먼저 확인해 보세요.";
			case "SIMILAR_EXISTS" -> "비슷한 주제의 글이 있어요. 겹치지 않게 다듬어 보세요.";
			case "NO_SIMILAR" -> "비슷한 글이 없어요.";
			default -> "중복 여부를 확인하지 못했어요.";
		};
	}

	private static String cut(String text) {
		return text.length() > RESULT_MAX ? text.substring(0, RESULT_MAX) + "…(잘림)" : text;
	}

	private Result finish(String type, String input, String answer, Report check, List<AgentStep> steps, Stop stop,
			int modelCalls, String error, long start) {
		Long runId = save(type, input, answer, steps, stop, modelCalls, error, start);
		steps.stream().filter(step -> !step.ok()).forEach(step -> ToolFailure.report(runId, step));
		return new Result(runId, Type.valueOf(type), answer, check, null, steps,
				steps.stream().map(AgentStep::tool).distinct().toList(), stop, modelCalls, millisSince(start));
	}

	/** 실행 로그. 저장에 실패해도 사용자 응답은 막지 않는다. */
	private Long save(String type, String input, String answer, List<AgentStep> steps, Stop stop, int modelCalls,
			String error, long start) {
		try {
			return jdbc.sql("""
					INSERT INTO agent_runs (request_type, input, steps, answer, stop_reason, model_calls, error, duration_ms)
					VALUES (:type, :input, CAST(:steps AS jsonb), :answer, :stop, :modelCalls, :error, :ms)
					RETURNING id""")
					.param("type", type)
					.param("input", input.length() > INPUT_MAX ? input.substring(0, INPUT_MAX) : input)
					.param("steps", JSON.writeValueAsString(steps))
					.param("answer", answer)
					.param("stop", stop.name())
					.param("modelCalls", modelCalls)
					.param("error", error)
					.param("ms", (int) millisSince(start))
					.query(Long.class)
					.single();
		}
		catch (RuntimeException ex) {
			log.warn("에이전트 실행 로그 저장 실패: {}", ex.getMessage());
			return null;
		}
	}

	private static long millisSince(long start) {
		return (System.nanoTime() - start) / 1_000_000;
	}
}
