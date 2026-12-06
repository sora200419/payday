package dev.payday.config;

import org.springframework.boot.http.converter.autoconfigure.ServerHttpMessageConvertersCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import tools.jackson.core.StreamReadFeature;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.type.LogicalType;

/**
 * Strict JSON for request bodies the server receives, and only those.
 *
 * <p>Boot's default mapper quietly accepts {@code 12.5} where a string is expected, truncates {@code 5.5} to
 * {@code 5} for a long and ignores unknown fields. For money that is not acceptable, so the MVC <em>server</em>
 * converter gets a strict copy of Boot's mapper. The global {@code JsonMapper} bean and the client side
 * ({@code RestClient}, used for PayPal later) keep Boot's lenient defaults on purpose: a provider adding a field to a
 * response must not break parsing. Never register the strict mapper as a bean.
 */
@Configuration(proxyBeanMethods = false)
public class StrictRequestJsonConfig {

	@Bean
	@Order(Ordered.LOWEST_PRECEDENCE)
	ServerHttpMessageConvertersCustomizer strictRequestJson(JsonMapper bootMapper) {
		JsonMapper strict = bootMapper.rebuild()
				.enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
				.disable(DeserializationFeature.ACCEPT_FLOAT_AS_INT)
				.enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
				.withCoercionConfig(LogicalType.Textual,
						c -> c.setCoercion(CoercionInputShape.Integer, CoercionAction.Fail)
							.setCoercion(CoercionInputShape.Float, CoercionAction.Fail)
							.setCoercion(CoercionInputShape.Boolean, CoercionAction.Fail))
				.withCoercionConfig(LogicalType.Integer,
						c -> c.setCoercion(CoercionInputShape.String, CoercionAction.Fail)
							.setCoercion(CoercionInputShape.Float, CoercionAction.Fail))
				.build();
		return builder -> builder.withJsonConverter(new JacksonJsonHttpMessageConverter(strict));
	}

}
