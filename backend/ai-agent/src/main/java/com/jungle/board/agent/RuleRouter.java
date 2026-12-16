package com.jungle.board.agent;

import com.jungle.board.agent.AgentService.Type;
import java.util.EnumSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 분류 모델(AgentService.classify)이 실패할 때만 쓰는 대체 분류기(2026-12-16부터). 평소 분류는 fast 모델이 한다.
 * 규칙(정규식)으로 요청 유형을 정하고, 유형마다 쓸 도구 하나와 인자를 정한다.
 * reasoning 모델은 호출마다 첫 글자까지 14~25초를 기다려서(2026-12-16 계측) 판단 호출 하나를 없애는 것이 가장 크게 줄인다.
 * 규칙이 둘 이상 걸리면(예: "1번 글 요약하고 비슷한 글도 찾아줘") 하나를 고를 수 없어 empty → 모델 루프로 보낸다.
 * 아무 규칙에도 안 걸리면 개발 공부 질문으로 보고 ask_board에 보낸다(게시판 도우미의 기본 용도).
 * shortcut: 규칙은 말투가 다양하면 놓친다(2026-12-16 시험 21개 중 3개를 놓쳐 단어를 늘렸다). 놓치는 문장이 쌓이면 유형별 예시 문장과 임베딩 거리로 분류한다.
 */
final class RuleRouter {

	/** tool이 null이면 인자를 규칙으로 못 뽑는 유형(SEARCH)이라 AgentService가 모델로 인자만 뽑는다. */
	record Route(Type type, String tool, Map<String, Object> args) {
	}

	private static final int FLAGS = Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE;
	// "1번 글", "12번 게시글", "#7", "3번 거"(뒤에 한글이 바로 붙는 "2번 거쳐"는 제외)
	private static final Pattern POST_ID = Pattern.compile(
			"#\\s*(\\d{1,9})|(\\d{1,9})\\s*번\\s*(?:글|게시글|게시물|거(?![가-힣])|것(?![가-힣]))", FLAGS);
	private static final Pattern READ = Pattern.compile("요약|정리|줄여|읽어|내용|보여|알려|뭐야|무슨", FLAGS);
	private static final Pattern WRITE = Pattern.compile(
			"(글|게시글|포스트|회고|후기|til|정리\\s*글)\\s*(을|를)?\\s*(쓰려|쓸려|쓰고\\s*싶|작성하려|작성할|써\\s*볼|어떻게\\s*써|뭐부터\\s*써)"
					+ "|제목\\s*(을|좀)?\\s*(추천|지어|만들어|바꿔|다듬어)|초안|태그\\s*(좀|를|을)?\\s*추천",
			FLAGS);
	private static final Pattern SEARCH = Pattern.compile(
			"찾아|검색|목록|모아\\s*줘|글\\s*(이\\s*)?(있어|있나|있을까|있니|있는지|있으면)", FLAGS);

	private RuleRouter() {
	}

	static Optional<Route> route(String message) {
		Set<Type> matched = EnumSet.noneOf(Type.class);
		Matcher id = POST_ID.matcher(message);
		Long postId = id.find() ? Long.valueOf(id.group(1) != null ? id.group(1) : id.group(2)) : null;
		if (postId != null && READ.matcher(message).find()) {
			matched.add(Type.READ);
		}
		if (WRITE.matcher(message).find()) {
			matched.add(Type.WRITE_HELP);
		}
		if (SEARCH.matcher(message).find()) {
			matched.add(Type.SEARCH);
		}
		if (matched.size() > 1) {
			return Optional.empty();
		}
		Type type = matched.isEmpty() ? Type.QUESTION : matched.iterator().next();
		return Optional.of(switch (type) {
			case READ -> new Route(type, "summarize_thread", Map.of("postId", postId));
			case WRITE_HELP -> new Route(type, "create_post_draft", Map.of("idea", message));
			case SEARCH -> new Route(type, null, Map.of());
			default -> new Route(Type.QUESTION, "ask_board", Map.of("question", message));
		});
	}
}
