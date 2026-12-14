package com.jungle.board.rag;

import java.util.LinkedHashMap;
import java.util.Map;

/** 가장 오래 안 쓴 것부터 버리는 작은 메모리 캐시. 서버 한 대 기준이다. */
class LruCache<K, V> {

	private final Map<K, V> map;

	LruCache(int maxSize) {
		// accessOrder=true: get할 때마다 맨 뒤로 옮겨서, 맨 앞이 가장 오래 안 쓴 항목이 된다.
		this.map = new LinkedHashMap<>(16, 0.75f, true) {
			@Override
			protected boolean removeEldestEntry(Map.Entry<K, V> eldest) {
				return size() > maxSize;
			}
		};
	}

	synchronized V get(K key) {
		return map.get(key);
	}

	synchronized void put(K key, V value) {
		map.put(key, value);
	}

	synchronized void clear() {
		map.clear();
	}

	/** 공백·대소문자만 다른 질문은 같은 질문으로 본다. */
	static String normalize(String question) {
		return question.strip().replaceAll("\\s+", " ").toLowerCase();
	}
}
