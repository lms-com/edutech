package com.lms.apigateway.filter;

import com.lms.apigateway.util.JwtUtils;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.cloud.gateway.filter.GatewayFilter;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class AuthenticationFilterTest {

    @Mock
    private JwtUtils jwtUtils;

    @Mock
    private ReactiveStringRedisTemplate redisTemplate;

    @Mock
    private GatewayFilterChain chain;

    @Test
    void rejectsRequestWithoutAuthorizationHeader() {
        AuthenticationFilter filterFactory = new AuthenticationFilter(jwtUtils, redisTemplate);
        GatewayFilter filter = filterFactory.apply(new AuthenticationFilter.Config());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/course-service/api/v1/courses/my-courses").build()
        );

        filter.filter(exchange, chain).block();

        assertEquals(HttpStatus.UNAUTHORIZED, exchange.getResponse().getStatusCode());
        verifyNoInteractions(chain);
    }

    @Test
    void allowsOptionalRouteWithoutAuthorizationHeader() {
        AuthenticationFilter filterFactory = new AuthenticationFilter(jwtUtils, redisTemplate);
        AuthenticationFilter.Config config = new AuthenticationFilter.Config();
        config.setOptional(true);
        GatewayFilter filter = filterFactory.apply(config);

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/course-service/api/v1/courses").build()
        );
        when(chain.filter(any())).thenReturn(Mono.empty());

        filter.filter(exchange, chain).block();

        verify(chain).filter(exchange);
    }

    @Test
    void injectsUserIdAndAuthoritiesForValidToken() {
        AuthenticationFilter filterFactory = new AuthenticationFilter(jwtUtils, redisTemplate);
        GatewayFilter filter = filterFactory.apply(new AuthenticationFilter.Config());

        when(jwtUtils.getUserId("valid-jwt")).thenReturn("user-123");
        when(jwtUtils.getAuthorities("valid-jwt")).thenReturn(List.of("LEARNER", "COURSE_LEARN"));
        when(jwtUtils.getDeviceFingerPrint("valid-jwt")).thenReturn("fp-abc");
        when(chain.filter(any())).thenReturn(Mono.empty());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/course-service/api/v1/courses/my-courses")
                        .header(HttpHeaders.AUTHORIZATION, "Bearer valid-jwt")
                        .build()
        );

        filter.filter(exchange, chain).block();

        ArgumentCaptor<ServerWebExchange> captor = ArgumentCaptor.forClass(ServerWebExchange.class);
        verify(chain).filter(captor.capture());
        HttpHeaders mutatedHeaders = captor.getValue().getRequest().getHeaders();
        assertEquals("user-123", mutatedHeaders.getFirst("X-User-Id"));
        assertEquals("LEARNER,COURSE_LEARN", mutatedHeaders.getFirst("X-User-Authorities"));
    }
}
