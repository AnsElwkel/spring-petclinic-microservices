package org.springframework.samples.petclinic.api;

import io.micrometer.observation.Observation;
import io.micrometer.observation.ObservationHandler;
import io.micrometer.observation.ObservationRegistry;
import mockwebserver3.MockResponse;
import mockwebserver3.MockWebServer;
import mockwebserver3.RecordedRequest;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.web.reactive.function.client.ClientRequestObservationContext;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;

import static org.assertj.core.api.Assertions.assertThat;

class LoadBalancedWebClientBuilderTest {

    private static final String TRACE_HEADER = "traceparent";

    private static final String TRACE_VALUE = "00-0af7651916cd43dd8448eb211c80319c-b7ad6b7169203331-01";

    private MockWebServer server;

    @BeforeEach
    void setUp() {
        server = new MockWebServer();
    }

    @AfterEach
    void shutdown() throws IOException {
        server.close();
    }

    @Test
    void builderPropagatesTraceContextToDownstreamServices() throws Exception {
        ObservationRegistry registry = ObservationRegistry.create();
        registry.observationConfig().observationHandler(new TraceHeaderInjectingHandler());
        DefaultListableBeanFactory beanFactory = new DefaultListableBeanFactory();
        beanFactory.registerSingleton("observationRegistry", registry);
        server.enqueue(new MockResponse.Builder().code(200).build());

        WebClient.Builder builder = new ApiGatewayApplication()
            .loadBalancedWebClientBuilder(beanFactory.getBeanProvider(ObservationRegistry.class));
        builder.build().get().uri(server.url("/owners/1").toString())
            .retrieve().toBodilessEntity().block();

        RecordedRequest request = server.takeRequest();
        assertThat(request.getHeaders().get(TRACE_HEADER)).isEqualTo(TRACE_VALUE);
    }

    private static class TraceHeaderInjectingHandler implements ObservationHandler<ClientRequestObservationContext> {

        @Override
        public void onStart(ClientRequestObservationContext context) {
            context.getSetter().set(context.getCarrier(), TRACE_HEADER, TRACE_VALUE);
        }

        @Override
        public boolean supportsContext(Observation.Context context) {
            return context instanceof ClientRequestObservationContext;
        }
    }
}
