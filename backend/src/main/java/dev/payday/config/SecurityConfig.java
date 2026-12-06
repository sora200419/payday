package dev.payday.config;

import dev.payday.auth.FirebaseAuthFilter;
import dev.payday.auth.IdTokenVerifier;
import dev.payday.error.ApiError;
import dev.payday.error.ErrorCode;
import dev.payday.user.UserService;
import jakarta.servlet.DispatcherType;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AnonymousAuthenticationFilter;

/**
 * Stateless bearer-token API. CSRF is off because there are no cookies or sessions: a browser cannot attach a Firebase
 * ID token to a cross-site request on its own.
 */
@Configuration(proxyBeanMethods = false)
public class SecurityConfig {

	/**
	 * There are no password users. Declaring this bean makes Boot skip its default in-memory user, whose random
	 * password it would otherwise print to the log at startup.
	 */
	@Bean
	UserDetailsService noPasswordUsers() {
		return username -> {
			throw new UsernameNotFoundException("This API has no password users");
		};
	}

	@Bean
	SecurityFilterChain apiSecurity(HttpSecurity http, IdTokenVerifier verifier, UserService userService)
			throws Exception {
		http.csrf(csrf -> csrf.disable())
			.httpBasic(basic -> basic.disable())
			.formLogin(form -> form.disable())
			.logout(logout -> logout.disable())
			.requestCache(cache -> cache.disable())
			.sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
			.addFilterBefore(new FirebaseAuthFilter(verifier, userService), AnonymousAuthenticationFilter.class)
			.authorizeHttpRequests(auth -> auth
				// Error dispatches carry the original request's decision; let them render.
				.dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
				// Only health is exposed (application.properties); other actuator paths answer 404.
				.requestMatchers("/actuator/**").permitAll()
				.requestMatchers("/api/admin/**").hasRole("ADMIN")
				.requestMatchers("/api/**").authenticated()
				.anyRequest().denyAll())
			.exceptionHandling(errors -> errors
				.authenticationEntryPoint((request, response, e) -> ApiError.write(response, ErrorCode.UNAUTHENTICATED))
				.accessDeniedHandler((request, response, e) -> ApiError.write(response, ErrorCode.FORBIDDEN)));
		return http.build();
	}

}
