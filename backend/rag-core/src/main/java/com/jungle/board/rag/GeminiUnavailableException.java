package com.jungle.board.rag;

/** Gemini를 쓸 수 없을 때(키 없음, 네트워크 오류, 한도 초과 등). API에서는 503으로 바뀐다. */
public class GeminiUnavailableException extends RuntimeException {

	public GeminiUnavailableException(String message, Throwable cause) {
		super(message, cause);
	}
}
