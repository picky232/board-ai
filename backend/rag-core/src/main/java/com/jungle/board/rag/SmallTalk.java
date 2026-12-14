package com.jungle.board.rag;

import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * 인사·감사·사용법 같은 가벼운 말에 정해 둔 문장으로 바로 답한다(Gemini 호출 없음).
 * 메시지 전체가 그 말일 때만 잡는다: "안녕, 스레드 질문 있어"는 평소처럼 검색으로 넘어간다.
 */
final class SmallTalk {

	private record Reply(Pattern pattern, String text, String textEn) {
	}

	private static final String END = "[\\s!~.?ㅎㅋ^]*$"; // 끝에 붙는 문장부호·ㅎㅎ·ㅋㅋ

	private static final List<Reply> REPLIES = List.of(
			reply("^(안녕|안녕하세요|안녕하십니까|하이|hi|hello|헬로|반가워|반가워요|반갑습니다|ㅎㅇ)" + END,
					"안녕하세요! 게시판 글과 댓글을 찾아서 근거와 함께 답해 드리는 AI 도우미예요. 운영체제, 네트워크, 알고리즘처럼 게시판에 올라온 주제로 편하게 물어보세요.",
					"Hi! I'm the AI assistant for this board. I find posts and comments and answer with sources. Ask me about topics like operating systems, networking or algorithms."),
			reply("^(고마워|고마워요|고맙습니다|감사|감사해|감사해요|감사합니다|땡큐|thanks|thank you|ㄱㅅ|ㄳ)" + END,
					"도움이 됐다니 다행이에요! 더 궁금한 게 있으면 언제든 물어보세요.",
					"Glad it helped! Feel free to ask anything else."),
			reply("^(너는?\\s*누구(야|니|예요|세요)?|뭐\\s*할\\s*수\\s*있어(요)?|무엇을\\s*할\\s*수\\s*있나요|도움말|사용법|어떻게\\s*(써|쓰는\\s*거야|사용해))" + END,
					"저는 이 게시판의 글과 댓글을 찾아서 답해 드려요. 질문하면 관련 글을 먼저 보여 드리고, 그 글을 근거로 답하면서 [#번호]로 출처를 표시해요. 게시판에 없는 개발 개념은 일반 지식으로 답하고 그렇다고 표시해요. 코드 작성이나 인터넷 검색은 도와드리지 못해요.",
					"I answer questions using the posts and comments on this board. I show the related posts first, then answer with sources marked like [#3]. If the board doesn't cover a programming topic, I answer from general knowledge and say so. I can't write code or search the web."),
			reply("^(잘\\s*가|바이|bye|ㅂㅂ|수고했어|수고하셨습니다|수고해)" + END,
					"수고하셨어요! 또 궁금한 게 생기면 불러 주세요.",
					"Bye! Come back anytime you have a question."),
			// 언어 요청: 질문마다 그 언어로 답하므로 "그 언어로 물어보면 된다"고 안내한다.
			// 말 그대로의 언어 요청만 잡는다. "What is a TLB? Answer in English."는 진짜 질문이라 통과.
			reply("^((please\\s+)?(answer|reply|respond|speak|talk)(\\s+to\\s+me)?\\s+in\\s+english(\\s+please)?|english\\s+please"
					+ "|can\\s+you\\s+(answer|speak|reply)\\s+in\\s+english|영어로\\s*(말해|대답해|답해|해)\\s*(줘|주세요|줄래)?)" + END,
					"영어로 질문하시면 영어로 답해 드려요. 게시판 글은 한국어지만 내용을 찾아서 영어로 설명해 드릴게요.",
					"Sure! Just ask your question in English and I'll answer in English. The posts here are written in Korean, but I can find them and explain in English."));

	private SmallTalk() {
	}

	private static Reply reply(String regex, String text, String textEn) {
		return new Reply(Pattern.compile(regex, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE), text, textEn);
	}

	static Optional<String> reply(String question, boolean english) {
		String q = question.strip();
		return REPLIES.stream()
				.filter(r -> r.pattern().matcher(q).matches())
				.map(r -> english ? r.textEn() : r.text())
				.findFirst();
	}
}
