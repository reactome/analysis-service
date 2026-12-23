package org.reactome.server.analysis.service.controller;

import com.itextpdf.kernel.exceptions.PdfException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactome.server.analysis.core.result.AnalysisStoredResult;
import org.reactome.server.analysis.core.result.utils.TokenUtils;
import org.reactome.server.graph.domain.model.Species;
import org.reactome.server.graph.service.SpeciesService;
import org.reactome.server.graph.utils.ReactomeGraphCore;
import org.reactome.server.tools.analysis.report.AnalysisReport;
import org.reactome.server.tools.analysis.report.exception.AnalysisExporterException;
import org.springframework.context.ApplicationContext;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.servlet.ServletOutputStream;
import javax.servlet.WriteListener;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * The PDF report's response, with the report itself, the token store and the
 * graph's species service stood in for: none of the analysis data or a graph
 * database is needed, so CI runs it.
 */
public class ReportControllerResponseTest {

    private static final String URL = "/report/{token}/{species}/{filename}.pdf";
    private static final byte[] PDF = "%PDF-1.7 a whole report %%EOF".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PART = "%PDF-1.7 half a rep".getBytes(StandardCharsets.US_ASCII);

    private AnalysisReport analysisReport;
    private ReportController controller;
    private MockMvc mockMvc;
    private Object previousContext;

    @BeforeEach
    public void setUp() {
        SpeciesService speciesService = mock(SpeciesService.class);
        Species human = new Species();
        human.setDbId(48887L);
        when(speciesService.getSpecies(any())).thenReturn(human);
        StaticApplicationContext context = new StaticApplicationContext();
        context.getBeanFactory().registerSingleton("speciesService", speciesService);
        context.refresh();
        previousContext = ReflectionTestUtils.getField(ReactomeGraphCore.class, "context");
        ReflectionTestUtils.setField(ReactomeGraphCore.class, "context", context);

        analysisReport = mock(AnalysisReport.class);
        controller = new ReportController();
        controller.setAnalysisReport(analysisReport);
        TokenUtils tokens = mock(TokenUtils.class);
        when(tokens.getFromToken(anyString())).thenReturn(mock(AnalysisStoredResult.class));
        controller.setToken(tokens);
        // The usage report after a PDF is sent: an address that cannot be
        // parsed, so it stops there and nothing is sent anywhere.
        ReflectionTestUtils.setField(controller, "reportURL", "http://[unparsable");
        ReflectionTestUtils.setField(controller, "reportUser", "test");
        ReflectionTestUtils.setField(controller, "reportPassword", "test");
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @AfterEach
    public void tearDown() {
        ReflectionTestUtils.setField(ReactomeGraphCore.class, "context", (ApplicationContext) previousContext);
    }

    /** The report writes these bytes to the stream it is given, then fails with this (or not, if null). */
    private void reportWrites(byte[] bytes, Exception failure) throws Exception {
        doAnswer(invocation -> {
            OutputStream os = invocation.getArgument(8);
            os.write(bytes);
            if (failure != null) throw failure;
            return null;
        }).when(analysisReport).create(any(AnalysisStoredResult.class), anyString(), anyLong(), anyInt(), anyBoolean(),
                anyString(), anyString(), anyString(), any(OutputStream.class));
    }

    private MvcResult request() throws Exception {
        return mockMvc.perform(get(URL, "TOKEN", "Homo sapiens", "report")).andReturn();
    }

    @Test
    public void aReportIsSentWhole_withItsLength() throws Exception {
        reportWrites(PDF, null);

        MockHttpServletResponse response = request().getResponse();

        assertEquals(200, response.getStatus());
        assertEquals("application/pdf", response.getContentType());
        assertArrayEquals(PDF, response.getContentAsByteArray());
        assertEquals(String.valueOf(PDF.length), response.getHeader("Content-Length"));
    }

    @Test
    public void aPdfFailure_isA500_notHalfAReport() throws Exception {
        reportWrites(PART, new PdfException("broken"));
        assertFailureIsA500();
    }

    @Test
    public void anIllegalState_isA500_notHalfAReport() throws Exception {
        reportWrites(PART, new IllegalStateException("broken"));
        assertFailureIsA500();
    }

    @Test
    public void anExporterFailure_isA500_notHalfAReport() throws Exception {
        reportWrites(PART, new AnalysisExporterException("broken", new RuntimeException()));
        assertFailureIsA500();
    }

    private void assertFailureIsA500() throws Exception {
        MockHttpServletResponse response = request().getResponse();

        assertEquals(500, response.getStatus());
        assertEquals(0, response.getContentAsByteArray().length, "no part of the report is sent");
        assertNotEquals("application/pdf", response.getContentType());
    }

    @Test
    public void aClientThatLeft_isNotAnswered() throws Exception {
        reportWrites(PDF, null);
        MockHttpServletResponse response = new MockHttpServletResponse() {
            @Override
            public ServletOutputStream getOutputStream() {
                return new ServletOutputStream() {
                    @Override
                    public void write(int b) throws IOException {
                        throw new IOException("Broken pipe");
                    }

                    @Override
                    public boolean isReady() {
                        return true;
                    }

                    @Override
                    public void setWriteListener(WriteListener listener) {
                    }
                };
            }
        };

        controller.generatePdfReport("TOKEN", "Homo sapiens", "report", 25, "TOTAL", false,
                "Modern", "Standard", "Barium Lithium", new MockHttpServletRequest(), response);

        assertNull(response.getErrorMessage(), "no error is sent to a client that has gone");
        assertEquals(200, response.getStatus());
    }
}
