package com.jungle.board.core.post;

/** 글이나 댓글이 저장됐다는 알림. 게시판은 누가 듣는지 모르고, 검색 색인(rag-core)이 듣고 그 글을 다시 색인한다. */
public record PostChangedEvent(long postId) {
}
