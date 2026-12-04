package com.lms.apigateway.filter;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class CorrelationIdFilterTest {

    @Test
    void generatesRequestIdWhenMissingAndPropagatesToResponse() {
        CorrelationIdFilter filter = new CorrelationIdFilter();
        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(any())).thenReturn(Mono.empty());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/course-service/api/v1/courses").build()
        );

        filter.filter(exchange, chain).block();

        ArgumentCaptor<ServerWebExchange> captor = ArgumentCaptor.forClass(ServerWebExchange.class);
        verify(chain).filter(captor.capture());

        String propagatedId = captor.getValue().getRequest().getHeaders().getFirst(CorrelationIdFilter.REQUEST_ID_HEADER);
        String responseId = exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.REQUEST_ID_HEADER);

        assertNotNull(propagatedId);
        assertFalse(propagatedId.isBlank());
        assertEquals(propagatedId, responseId);
    }

    @Test
    void preservesExistingRequestIdHeader() {
        CorrelationIdFilter filter = new CorrelationIdFilter();
        GatewayFilterChain chain = mock(GatewayFilterChain.class);
        when(chain.filter(any())).thenReturn(Mono.empty());

        MockServerWebExchange exchange = MockServerWebExchange.from(
                MockServerHttpRequest.get("/course-service/api/v1/courses")
                        .header(CorrelationIdFilter.REQUEST_ID_HEADER, "req-trace-999")
                        .build()
        );

        filter.filter(exchange, chain).block();

        assertEquals("req-trace-999", exchange.getResponse().getHeaders().getFirst(CorrelationIdFilter.REQUEST_ID_HEADER));
    }
}
