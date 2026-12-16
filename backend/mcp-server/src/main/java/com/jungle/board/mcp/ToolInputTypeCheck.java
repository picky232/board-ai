package com.jungle.board.mcp;

import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

/**
 * 도구 인자의 타입을 Spring AI가 Java 값으로 바꾸기 "전에" 검사한다.
 * postId 자리에 "abc"처럼 바꿀 수 없는 값이 오면 Spring AI는 Jackson 오류 원문을 돌려주고, 우리 도구 메서드(검사·로그)까지 오지 않는다.
 * 그래서 Spring AI가 만든 도구 목록 Bean의 각 도구 앞에 이 검사를 끼워, "[INVALID_INPUT] ... 고쳐서 다시 호출해 주세요"로 거절하고 로그에 남긴다.
 * 받아들이는 값은 Jackson과 같게 둔다: "42"처럼 숫자로 바꿀 수 있는 글자는 통과(모델이 숫자를 따옴표로 감싸는 흔한 실수).
 */
@Component
class ToolInputTypeCheck implements BeanPostProcessor {

	private static final int SHOWN_MAX = 30;

	// BeanPostProcessor는 다른 Bean보다 먼저 만들어진다. ToolRunner(DB 필요)는 첫 거절 때 꺼낸다.
	private final ObjectProvider<ToolRunner> runner;

	ToolInputTypeCheck(ObjectProvider<ToolRunner> runner) {
		this.runner = runner;
	}

	@Override
	public Object postProcessAfterInitialization(Object bean, String beanName) {
		if (bean instanceof List<?> list && !list.isEmpty() && list.stream().allMatch(SyncToolSpecification.class::isInstance)) {
			return list.stream().map(spec -> wrap((SyncToolSpecification) spec)).toList();
		}
		return bean;
	}

	private SyncToolSpecification wrap(SyncToolSpecification spec) {
		Object properties = spec.tool().inputSchema().get("properties");
		Map<?, ?> schema = properties instanceof Map<?, ?> map ? map : Map.of();
		return new SyncToolSpecification(spec.tool(), (context, request) -> {
			Map<String, Object> args = request.arguments() == null ? Map.of() : request.arguments();
			String error = typeError(schema, args);
			if (error == null) {
				return spec.callHandler().apply(context, request);
			}
			return runner.getObject().run(spec.tool().name(), args, false, () -> {
				throw new IllegalArgumentException(error);
			});
		});
	}

	/** 스키마 type과 맞지 않는 첫 인자를 설명한다. 모두 맞으면 null. 스키마에 없는 인자와 null은 도구가 직접 검사한다. */
	static String typeError(Map<?, ?> schema, Map<String, Object> args) {
		for (Map.Entry<String, Object> arg : args.entrySet()) {
			Object value = arg.getValue();
			if (value == null || !(schema.get(arg.getKey()) instanceof Map<?, ?> property)) {
				continue;
			}
			String type = String.valueOf(property.get("type"));
			boolean ok = switch (type) {
				case "integer" -> value instanceof Number || value instanceof String s && s.matches("-?\\d{1,18}");
				case "array" -> value instanceof List;
				default -> true;
			};
			if (!ok) {
				String shown = String.valueOf(value);
				shown = shown.length() > SHOWN_MAX ? shown.substring(0, SHOWN_MAX) + "…" : shown;
				return arg.getKey() + "는 " + ("integer".equals(type) ? "정수여야" : "배열이어야") + " 해요(받은 값: " + shown
						+ "). 고쳐서 다시 호출해 주세요.";
			}
		}
		return null;
	}
}
