package org.springframework.samples.petclinic.visits.web;

import java.util.List;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.samples.petclinic.visits.model.Visit;
import org.springframework.samples.petclinic.visits.model.VisitRepository;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;


import static java.util.Arrays.asList;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest(VisitResource.class)
@ActiveProfiles("test")
@Import(VisitResourceTest.MetricsTestConfiguration.class)
class VisitResourceTest {

    private static final String CREATE_VISIT_PATH = "/owners/1/pets/7/visits";
    private static final int VISIT_ID = 42;
    private static final int MAX_DESCRIPTION_LENGTH = 8192;

    @Autowired
    MockMvc mvc;

    @Autowired
    MeterRegistry meterRegistry;

    @MockitoBean
    VisitRepository visitRepository;

    @Test
    void shouldFetchVisits() throws Exception {
        double countBefore = createdVisitsCount();
        given(visitRepository.findByPetIdIn(asList(111, 222)))
            .willReturn(
                asList(
                    Visit.VisitBuilder.aVisit()
                        .id(1)
                        .petId(111)
                        .build(),
                    Visit.VisitBuilder.aVisit()
                        .id(2)
                        .petId(222)
                        .build(),
                    Visit.VisitBuilder.aVisit()
                        .id(3)
                        .petId(222)
                        .build()
                )
            );

        mvc.perform(get("/pets/visits?petId=111,222"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$.items[0].id").value(1))
            .andExpect(jsonPath("$.items[1].id").value(2))
            .andExpect(jsonPath("$.items[2].id").value(3))
            .andExpect(jsonPath("$.items[0].petId").value(111))
            .andExpect(jsonPath("$.items[1].petId").value(222))
            .andExpect(jsonPath("$.items[2].petId").value(222));

        assertThat(createdVisitsCount()).isEqualTo(countBefore);
    }

    @Test
    void shouldCountANewVisitAfterSavingIt() throws Exception {
        double countBefore = createdVisitsCount();
        given(visitRepository.save(any(Visit.class))).willAnswer(invocation -> {
            assertThat(createdVisitsCount()).isEqualTo(countBefore);
            Visit visit = invocation.getArgument(0);
            visit.setId(VISIT_ID);
            return visit;
        });

        mvc.perform(post(CREATE_VISIT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Synthetic checkup"}
                    """))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(VISIT_ID))
            .andExpect(jsonPath("$.petId").value(7));

        assertThat(createdVisitsCount()).isEqualTo(countBefore + 1);
    }

    @Test
    void shouldNotCountAnExistingVisitSave() throws Exception {
        double countBefore = createdVisitsCount();
        given(visitRepository.save(any(Visit.class))).willAnswer(invocation -> invocation.getArgument(0));

        mvc.perform(post(CREATE_VISIT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"id":%d,"description":"Updated synthetic checkup"}
                    """.formatted(VISIT_ID)))
            .andExpect(status().isCreated())
            .andExpect(jsonPath("$.id").value(VISIT_ID));

        assertThat(createdVisitsCount()).isEqualTo(countBefore);
    }

    @Test
    void shouldNotCountAnInvalidVisit() throws Exception {
        double countBefore = createdVisitsCount();
        String body = """
            {"description":"%s"}
            """.formatted("x".repeat(MAX_DESCRIPTION_LENGTH + 1));

        mvc.perform(post(CREATE_VISIT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(visitRepository);
        assertThat(createdVisitsCount()).isEqualTo(countBefore);
    }

    @Test
    void shouldNotCountAFailedVisitSave() {
        double countBefore = createdVisitsCount();
        given(visitRepository.save(any(Visit.class)))
            .willThrow(new DataAccessResourceFailureException("Synthetic save failure"));

        assertThatThrownBy(() -> mvc.perform(post(CREATE_VISIT_PATH)
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                    {"description":"Synthetic checkup"}
                    """)))
            .hasRootCauseInstanceOf(DataAccessResourceFailureException.class);

        assertThat(createdVisitsCount()).isEqualTo(countBefore);
    }

    private double createdVisitsCount() {
        return meterRegistry.get("petclinic.visits.created").counter().count();
    }

    @TestConfiguration
    static class MetricsTestConfiguration {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @Test
    void shouldFetchAllVisitsOfPetWithoutDates() throws Exception {
        given(visitRepository.findByPetId(7))
            .willReturn(List.of(Visit.VisitBuilder.aVisit().id(1).petId(7).build()));

        mvc.perform(get("/owners/1/pets/7/visits"))
            .andExpect(status().isOk())
            .andExpect(jsonPath("$[0].id").value(1));

        verify(visitRepository).findByPetId(7);
    }

    @Test
    void shouldRejectFromAfterTo() throws Exception {
        mvc.perform(get("/owners/1/pets/7/visits?from=2026-01-16&to=2026-01-15"))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(visitRepository);
    }

    @Test
    void shouldRejectInvalidDate() throws Exception {
        mvc.perform(get("/owners/1/pets/7/visits?from=2026-13-01"))
            .andExpect(status().isBadRequest());

        verifyNoInteractions(visitRepository);
    }
}
