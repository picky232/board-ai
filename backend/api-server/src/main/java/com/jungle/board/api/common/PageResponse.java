package com.jungle.board.api.common;

import java.util.List;
import java.util.function.Function;
import org.springframework.data.domain.Page;

/** Spring Data의 Page를 그대로 JSON으로 내보내지 않고, API 계약으로 쓸 필드만 고정한다. */
public record PageResponse<T>(List<T> items, int page, int size, long totalElements, int totalPages) {

	public static <E, T> PageResponse<T> of(Page<E> page, Function<E, T> mapper) {
		return new PageResponse<>(page.map(mapper).getContent(), page.getNumber(), page.getSize(),
				page.getTotalElements(), page.getTotalPages());
	}
}
