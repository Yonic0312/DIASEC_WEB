package com.diasec.diasec_backend.config;

import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationProvider;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.diasec.diasec_backend.security.CustomUserDetailsService;
import com.diasec.diasec_backend.security.CustomUsernamePasswordAuthenticationFilter;
import com.diasec.diasec_backend.security.OAuth2FailureHandler;
import com.diasec.diasec_backend.service.MemberService;

import jakarta.servlet.http.HttpServletResponse;

import java.util.Arrays;
import java.util.List;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final OAuth2FailureHandler oAuthFailureHandler;
    private final CustomOAuth2UserService customOAuth2UserService;
    private final CustomUserDetailsService customUserDetailsService;
    private final PasswordEncoder passwordEncoder;
    private final ClientRegistrationRepository clientRegistrationRepository;
    private final AuthenticationConfiguration authenticationConfiguration;
    private final MemberService memberService;

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {
        CustomUsernamePasswordAuthenticationFilter customFilter =
            new CustomUsernamePasswordAuthenticationFilter(
                authenticationManager(authenticationConfiguration),
                memberService
            );

        customFilter.setAuthenticationFailureHandler((request, response, exception) -> {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.getWriter().write("로그인 실패 : " + exception.getMessage());
        });
        
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource()))
            .csrf(csrf -> csrf.disable())
            .authorizeHttpRequests(auth -> auth
                // 사업자등록증은 관리자만 접근
                .requestMatchers("/uploads/BizPartner/**").hasRole("ADMIN")
                // 1. 정적/업로드
                .requestMatchers( "/uploads/**", "/css/**", "/js/**", "/img/**").permitAll()

                // 2. 공개 GET API (조회는 공개)
                .requestMatchers(HttpMethod.GET, "/api/review/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/review/eligible").authenticated()
                .requestMatchers(HttpMethod.GET, 
                    "/api/collections/**",
                    "/api/product/**",
                    "/api/event/**",
                    "/api/faq/**",
                    "/api/notice/**",
                    "/api/review/**",
                    "/api/inquiry/list",
                    "/popupClose.html",
                    "/login/**", 
                    "/oauth2/**"
                ).permitAll()

                // 3. 회원 관련 공개(로그인/회원가입 등)
                .requestMatchers(
                    "/api/member/login", "/api/member/register",
                    "/api/member/findId", "/api/member/findPwd",
                    "/api/member/check-id", 
                    "/api/member/check-email", "/api/member/me", "/api/member/check-phone", 
                    "/api/member/link-social", "/api/member/link-social/pending",
                    "/api/sms/**", "/login/**", "/oauth2/**", "/error"
                ).permitAll()

                .requestMatchers(HttpMethod.POST, "/api/credit/add", "/api/credit/manual").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/credit/**").hasRole("ADMIN")

                // 4. 비회원 주문 관련
                .requestMatchers(
                    "/api/order/insert", "/api/order/guest-search", "/api/order/detail/**",
                    "/api/order/cancel", "/api/order/cancelRequest", "/api/order/claim", "/api/order/guest-reset-password", "/api/order/update-retouch",
                    "/api/order/retouch/*/approve", "/api/order/retouch/*/reject"
                ).permitAll()

                .requestMatchers(
                    "/api/biz-partner/apply",
                    "/api/biz-partner/my-status"
                ).authenticated()

                .requestMatchers(HttpMethod.POST, "/api/review/guest-eligible", "/api/review/guest-write").permitAll()

                .requestMatchers(HttpMethod.PATCH, "/api/faq/view/**").permitAll()

                // 5. 관리자
                .requestMatchers("/api/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/product/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/event/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.PUT, "/api/event/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/event/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/collections/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/collections/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/faq/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.PATCH, "/api/faq/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/faq/**").hasRole("ADMIN")
                .requestMatchers("/api/order/delete", "/api/inquiry/answer").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/review/admin/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/review/hide/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.DELETE, "/api/review/delete/**").hasRole("ADMIN")

                .requestMatchers(
                    "/api/member/list",
                    "/api/member/change-role",
                    "/api/member/reset-password",
                    "/api/member/update-member"
                ).hasRole("ADMIN")

                // 3. 로그인 사용자만 가능
                .requestMatchers("/api/member/**").authenticated()
                .requestMatchers("/api/order/**").authenticated()
                .requestMatchers("/api/review/**").authenticated()
                .requestMatchers("/api/wishlist/**").authenticated()
                .requestMatchers("/api/inquiry/**").authenticated()
                .requestMatchers("/api/notice/**").hasRole("ADMIN")

                // 4. 나머지
                .anyRequest().authenticated()
            )
            .exceptionHandling(exception -> exception
                .authenticationEntryPoint((request, response, authException) -> {

                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"error\":\"인증이 필요합니다.\"}");
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json;charset=UTF-8");
                    response.getWriter().write("{\"error\":\"접근 권한이 없습니다.\"}");
                })
            )
            .addFilterBefore(
                customFilter,
                UsernamePasswordAuthenticationFilter.class
            )
            .oauth2Login(oauth2 -> oauth2
                .loginPage("/login")
                .authorizationEndpoint(endpoint -> endpoint
                    .authorizationRequestResolver(
                        new CustomAuthorizationRequestResolver(clientRegistrationRepository)
                    )
                )
                .userInfoEndpoint(userInfo -> userInfo.userService(customOAuth2UserService))

                .failureHandler(oAuthFailureHandler)

                .successHandler((request, response, authentication) -> {
                    SecurityContextHolder.getContext().setAuthentication(authentication);
                    request.getSession().setAttribute("member", authentication.getPrincipal());
                    // response.sendRedirect("/popupClose.html");
                    response.sendRedirect("http://localhost:3001/popupClose.html?status=SUCCESS");
                })
            );

        return http.build();
    }

    @Bean
    public AuthenticationProvider authenticationProvider() {
        DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
        provider.setUserDetailsService(customUserDetailsService);
        provider.setPasswordEncoder(passwordEncoder);
        return provider;
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration config = new CorsConfiguration();
        config.setAllowCredentials(true); // 이 줄 꼭 있어야 합니다!
        config.setAllowedOrigins(List.of("http://localhost:3001"));
        config.setAllowedMethods(Arrays.asList("GET", "POST", "PUT", "DELETE", "OPTIONS", "PATCH"));
        config.setAllowedHeaders(Arrays.asList("Authorization", "Content-Type", "X-Requested-With"));
        config.setExposedHeaders(Arrays.asList("Authorization"));

        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", config);
        return source;
    }
}