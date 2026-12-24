package org.reactome.server.analysis.service.controller;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.ClassPathBeanDefinitionScanner;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.stereotype.Controller;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.GenericWebApplicationContext;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.Locale;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The PDF report is no longer made here (reports are made by a separate
 * service): its former route answers Spring's normal not-found.
 * <p>
 * Every controller of the service is mapped, without its collaborators (no
 * autowiring), so neither the analysis data nor a graph database is needed and
 * CI runs it.
 */
public class ReportRouteGoneTest {

    private GenericWebApplicationContext context;
    private MockMvc mockMvc;

    @BeforeEach
    public void setUp() {
        context = new GenericWebApplicationContext(new MockServletContext());
        ClassPathBeanDefinitionScanner scanner = new ClassPathBeanDefinitionScanner(context, false);
        scanner.setIncludeAnnotationConfig(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Controller.class));
        // Every package the application scans, libraries included.
        scanner.scan("org.reactome.server");
        context.registerBean(RequestMappingHandlerMapping.class);
        context.refresh();
        mockMvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterEach
    public void tearDown() {
        context.close();
    }

    @Test
    public void theServiceRoutesAreMapped() {
        // The instrument: the service's own routes are mapped, so a 404 below is not an empty mapping.
        RequestMappingHandlerMapping mapping = context.getBean(RequestMappingHandlerMapping.class);
        assertTrue(mapping.getHandlerMethods().keySet().stream()
                .anyMatch(info -> info.getPatternValues().stream().anyMatch(p -> p.startsWith("/token/"))));
        // No route anywhere makes a report: none names one, ends in .pdf or produces a PDF.
        assertFalse(mapping.getHandlerMethods().keySet().stream()
                .anyMatch(info -> info.getPatternValues().stream()
                        .anyMatch(p -> p.toLowerCase(Locale.ROOT).contains("report") || p.toLowerCase(Locale.ROOT).endsWith(".pdf"))
                        || info.getProducesCondition().getProducibleMediaTypes().contains(MediaType.APPLICATION_PDF)));
    }

    @Test
    public void theFormerReportRouteIsNotFound() throws Exception {
        mockMvc.perform(get("/report/{token}/{species}/{filename}.pdf", "a-token", "Homo sapiens", "report"))
                .andExpect(status().isNotFound());
    }
}
