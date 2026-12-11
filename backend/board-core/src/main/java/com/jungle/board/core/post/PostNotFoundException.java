package com.jungle.board.core.post;

public class PostNotFoundException extends RuntimeException {

	public PostNotFoundException(long postId) {
		super("게시글을 찾을 수 없습니다: " + postId);
	}
}
