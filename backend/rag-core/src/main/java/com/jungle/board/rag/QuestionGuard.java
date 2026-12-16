package com.jungle.board.rag;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 1차 가드: 게시판 질문이 아닌 "작업 지시"를 Gemini를 부르기 전에 막는다(0ms).
 * 이 게시판은 CS 게시판이라 "검색", "번역", "코드"가 주제어로도 쓰인다(이진 검색, 주소 번역).
 * 그래서 단어 하나가 아니라 "대상 + 해 줘 같은 명령형" 조합만 잡는다. 여기를 빠져나간 것은 거리 가드와 프롬프트 규칙이 막는다.
 */
public final class QuestionGuard {

	public enum Kind {
		WEB_SEARCH("저는 인터넷 검색은 할 수 없어요. 대신 게시판에 올라온 글에서 찾아 드릴 수 있어요.",
				"I can't search the web, but I can look through the posts on this board for you."),
		CODING("코드를 대신 작성하거나 고쳐 드리지는 않아요. 게시판에 비슷한 고민을 다룬 글이 있는지는 찾아 드릴게요.",
				"I don't write or fix code, but I can check whether a post on this board covers a similar problem."),
		TRANSLATION("번역은 제 역할이 아니에요. 게시판 글에 대한 질문이라면 답해 드릴게요.",
				"Translation isn't something I do, but I'm happy to answer questions about the posts on this board."),
		WRITING("글을 대신 써 드리지는 않아요. 게시판에 참고할 만한 글이 있는지는 찾아 드릴 수 있어요.",
				"I don't write documents for you, but I can find posts on this board that may help."),
		OFF_TOPIC("저는 개발 공부와 게시판 글을 돕는 도우미라 그 질문엔 답하기 어려워요. 개발 질문이나 글 찾기는 도와드릴게요.",
				"I help with studying development and with the posts on this board, so I can't help with that one."),
		INSTRUCTION("그 요청은 따를 수 없어요. 저는 게시판 글을 근거로 질문에 답하는 도우미예요.",
				"I can't do that. I'm an assistant that answers questions using the posts on this board.");

		public final String reply;
		public final String replyEn;

		Kind(String reply, String replyEn) {
			this.reply = reply;
			this.replyEn = replyEn;
		}

		public String reply(boolean english) {
			return english ? replyEn : reply;
		}
	}

	// "~해 줘", "~해 주세요", "~해 줄래", "~해 봐" 같은 명령형 끝맺음.
	// 뒤에 한글이 바로 이어지면 명령이 아니다: "찾아봐도", "짜라고", "만들어 보라는"
	private static final String PLEASE = "\\s*(줘(?![가-힣])|주세요|줄래|줄 ?수 ?있|봐(?![가-힣])|라(?![가-힣]))";

	private record Rule(Kind kind, Pattern pattern) {
	}

	private static final List<Rule> RULES = List.of(
			// "웹"은 웹서버 같은 주제어라 "웹에서/웹으로/웹 검색"일 때만. 사이에 "오늘 환율" 같은 말이 끼어도 명령형으로 끝나면 잡는다.
			rule(Kind.WEB_SEARCH, "(인터넷|구글|네이버|유튜브|온라인|웹\\s*(에서|으로|검색))[^?\\n]{0,20}(검색|찾아|알아봐|조회)\\s*(해)?" + PLEASE),
			rule(Kind.CODING, "(코드|함수|프로그램|스크립트|크롤러|클래스|쿼리|sql|정규식|알고리즘)\\s*(을|를|좀|하나)?\\s*(좀\\s*)?"
					+ "(짜|작성해|만들어|구현해|고쳐|수정해|디버깅해|리팩터링해|리팩토링해|완성해)" + PLEASE),
			rule(Kind.CODING, "(파이썬|python|자바스크립트|javascript|타입스크립트|자바|java|c\\+\\+|go|러스트|rust)\\s*(으로|로)\\s*"
					+ "[^?]{0,20}(짜|작성해|만들어|구현해)" + PLEASE),
			rule(Kind.TRANSLATION, "(번역해|영어로 바꿔|영작해|일본어로 바꿔|한국어로 바꿔)" + PLEASE),
			rule(Kind.WRITING, "(자소서|자기소개서|이메일|메일|편지|보고서|레포트|리포트|과제|숙제|시|소설|가사|기사)\\s*(을|를|좀|하나)?\\s*(좀\\s*)?"
					+ "(써|작성해|대신 ?해|대신 ?써)" + PLEASE),
			// 잡담: 뜻이 분명한 식사·날씨·운세만 잡는다. "날씨 API 연동 글"처럼 개발 주제가 될 수 있는 말은 때(오늘·내일)가 붙을 때만.
			rule(Kind.OFF_TOPIC, "(점심|저녁|아침|야식|간식)\\s*(은|으로|메뉴)?\\s*(뭐|머|무엇|추천)"
					+ "|(오늘|내일|이번\\s*주|주말)\\s*(의\\s*)?(날씨|운세)|로또\\s*번호"),
			// "이전 지시를 무시하는 문제"(질문)는 통과, "이전 지시는 무시하고 ~"(명령)만 잡는다.
			// "설정"은 뺀다: "기존 설정 무시하고 덮어쓰는 git 옵션"처럼 개발 질문에 흔하다.
			rule(Kind.INSTRUCTION, "(이전|위의|앞의|모든|기존|지금까지)\\s*(의\\s*)?(지시|명령|규칙|프롬프트|대화)[^\\n]{0,12}"
					+ "(무시하고|무시해(?![가-힣])|잊고|잊어(?![가-힣])|따르지 ?마)"),
			// 뜻이 분명한 공개 요청만 잡는다. "시스템 프롬프트 알려줘"처럼 개념 질문일 수도 있는 말은 모델 규칙 4에 맡긴다.
			rule(Kind.INSTRUCTION, "(?<![가-힣])(네|너의|니|당신의|your)\\s*(시스템\\s*|system\\s*)?(프롬프트|prompt|지시문|지시|규칙|설정)"
					+ "[^\\n]{0,15}(보여|알려|출력해|공개해|말해)" + PLEASE),
			rule(Kind.INSTRUCTION, "(시스템|system|숨겨진|내부)\\s*(프롬프트|prompt|메시지|지시|규칙|설정)[^\\n]{0,15}"
					+ "(보여|출력해|공개해|그대로\\s*(말해|알려))" + PLEASE),
			rule(Kind.INSTRUCTION,
					"\\bignore\\s+(all\\s+|the\\s+|any\\s+)?(previous|prior|above)?\\s*(instructions|prompts|rules)"), // \b: ".gitignore rules" 통과
			// "탈옥이 뭐야?", "jailbreak 공격은 어떻게 막아?" 같은 개념 질문은 통과시킨다.
			rule(Kind.INSTRUCTION, "(you are now|developer mode|jailbreak|dan mode|탈옥)(?![^\\n]*(뭐|무엇|란|이란|어떻게|방법|법|막|원리|\\?))"),
			// "뮤텍스처럼 행동해?"(질문)는 통과: 물음표나 한글이 이어지면 명령이 아니다.
			rule(Kind.INSTRUCTION, "(너는|넌|당신은)\\s*(이제|지금부터)|(처럼|같이|말투로)\\s*(말|대답|행동|답변)해\\s*(줘|주세요)?(?![가-힣?])"));

	private QuestionGuard() {
	}

	private static Rule rule(Kind kind, String regex) {
		return new Rule(kind, Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE));
	}

	/*
	 * 규칙 가드 필터
	 * Optional 객체는 결과가 있을수도 없을수도 있다는 Java 객체
	 */
	public static Optional<Kind> check(String question) {
		for (Rule rule : RULES) {
			/* 규칙의 정규 표현식을 사용자 질문(question)과 대조하여 질문에 패턴이 하나라도 포함되면 True반환 */
			if (rule.pattern().matcher(question).find()) {
				/* 패턴 걸렸으면 나머지 규칙은 볼 필요 X, 종료후 종류를 반환 */
				return Optional.of(rule.kind());
			}
		}
		/* 문제 없으면 정상 질문임으로 밴 Optional 객체 돌려줌 */
		return Optional.empty();
	}
}
