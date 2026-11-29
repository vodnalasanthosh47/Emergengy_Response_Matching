package com.spe.notification.config;

import java.net.http.HttpClient;
import org.slf4j.MDC;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

/** The HTTP client for the Coordinator's internal API. */
@Configuration
public class CoordinatorClientConfig {

    public static final String INTERNAL_TOKEN_HEADER = "X-Internal-Token";

    @Bean
    public RestClient coordinatorRestClient(AppProperties props) {
        return build(props.coordinator());
    }

    /**
     * Base URL, timeouts, the internal token on every call, and the current request's
     * X-Request-Id (from the logging context), so the Coordinator's logs line up with ours.
     */
    public static RestClient build(AppProperties.Coordinator c) {
        HttpClient http = HttpClient.newBuilder().connectTimeout(c.timeout()).build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(http);
        factory.setReadTimeout(c.timeout());

        return RestClient.builder()
                .baseUrl(c.url())
                .requestFactory(factory)
                .defaultHeader(INTERNAL_TOKEN_HEADER, c.internalToken())
                .requestInterceptor((request, body, execution) -> {
                    String id = MDC.get(RequestIdFilter.MDC_KEY);
                    if (id != null) {
                        request.getHeaders().set(RequestIdFilter.HEADER, id);
                    }
                    return execution.execute(request, body);
                })
                .build();
    }
}
