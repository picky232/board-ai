package com.jungle.board.rag;

import java.util.ArrayList;
import java.util.List;

/**
 * 글 하나를 검색용 조각(청크)으로 자른다.
 * 본문을 500자씩 자르되 100자씩 겹치게 해서, 문장이 경계에서 잘려도 앞뒤 조각 중 하나에는 온전히 남게 한다.
 * 모든 조각 앞에 제목과 태그를 붙여, 본문 중간 조각만 봐도 무슨 글인지 알 수 있게 한다.
 */
public final class TextChunker {

	static final int SIZE = 500;
	static final int OVERLAP = 100;

	private TextChunker() {
	}

	public static List<String> chunk(String title, List<String> tags, String body) {
		String header = "제목: " + title + "\n태그: " + String.join(", ", tags) + "\n\n";
		List<String> chunks = new ArrayList<>();
		int start = 0;
		while (true) {
			int end = Math.min(start + SIZE, body.length());
			// 이모지처럼 글자 2칸짜리 문자가 반으로 잘리지 않게 한 칸 앞에서 자른다
			if (end < body.length() && Character.isHighSurrogate(body.charAt(end - 1))) {
				end--;
			}
			chunks.add(header + body.substring(start, end));
			if (end == body.length()) {
				return chunks;
			}
			start = end - OVERLAP;
		}
	}
}
