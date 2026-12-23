package org.reactome.server.analysis.service.controller;

import com.itextpdf.kernel.exceptions.PdfException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.reactome.server.analysis.core.result.AnalysisStoredResult;
import org.reactome.server.analysis.core.result.utils.TokenUtils;
import org.reactome.server.analysis.service.handler.HandlerExceptionResolverImpl;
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
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import javax.servlet.ServletOutputStream;
import javax.servlet.WriteListener;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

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
    /** Part of a report, larger than the response's buffer, as a real report would be. */
    private static final byte[] PART = part();

    private AnalysisReport analysisReport;
    private ReportController controller;
    private MockMvc mockMvc;
    private Object previousContext;

    private static byte[] part() {
        byte[] part = new byte[64 * 1024];
        Arrays.fill(part, (byte) 'x');
        byte[] head = "%PDF-1.7".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(head, 0, part, 0, head.length);
        return part;
    }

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
        mockMvc = MockMvcBuilders.standaloneSetup(controller)
                .setHandlerExceptionResolvers(new HandlerExceptionResolverImpl())
                .build();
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

    private MockHttpServletResponse request() throws Exception {
        return mockMvc.perform(get(URL, "TOKEN", "Homo sapiens", "report")).andReturn().getResponse();
    }

    private void report(MockHttpServletResponse response) throws InterruptedException {
        controller.generatePdfReport("TOKEN", "Homo sapiens", "report", 25, "TOTAL", false,
                "Modern", "Standard", "Barium Lithium", new MockHttpServletRequest(), response);
    }

    @Test
    public void aReportIsSentWhole_withItsLength() throws Exception {
        reportWrites(PDF, null);

        MockHttpServletResponse response = request();

        assertEquals(200, response.getStatus());
        assertEquals("application/pdf", response.getContentType());
        assertArrayEquals(PDF, response.getContentAsByteArray());
        assertEquals(String.valueOf(PDF.length), response.getHeader("Content-Length"));
    }

    @Test
    public void aPdfFailure_isTheService500() throws Exception {
        reportWrites(PART, new PdfException("broken"));
        assertTheService500();
    }

    @Test
    public void anIllegalState_isTheService500() throws Exception {
        reportWrites(PART, new IllegalStateException("broken"));
        assertTheService500();
    }

    @Test
    public void anExporterFailure_isTheService500() throws Exception {
        reportWrites(PART, new AnalysisExporterException("broken", new RuntimeException()));
        assertTheService500();
    }

    @Test
    public void aRuntimeFailure_isTheService500() throws Exception {
        reportWrites(PART, new NullPointerException());
        assertTheService500();
    }

    /** A 500 in the service's own error format (AnalysisError's JSON), with no part of the PDF. */
    private void assertTheService500() throws Exception {
        MockHttpServletResponse response = request();

        assertEquals(500, response.getStatus());
        assertEquals("application/json", response.getContentType());
        String body = response.getContentAsString();
        assertFalse(body.contains("%PDF"), "no part of the report is sent");
        assertTrue(body.trim().startsWith("{\"code\":500,"), body);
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

        report(response);

        assertNull(response.getErrorMessage(), "no error is sent to a client that has gone");
        assertEquals(200, response.getStatus());
    }

    /**
     * Two reports are made at once. A request interrupted while it waits for
     * one of the two must not take a slot with it: afterwards, two reports can
     * still be made at once.
     */
    @Test
    public void anInterruptedWaiter_leavesBothSlots() throws Exception {
        List<Thread> threads = new ArrayList<>();
        CountDownLatch finish = new CountDownLatch(1);
        try {
            // Two reports that hold both slots until told to finish.
            CountDownLatch firstTwoIn = new CountDownLatch(2);
            doAnswer(invocation -> {
                firstTwoIn.countDown();
                finish.await();
                return null;
            }).when(analysisReport).create(any(AnalysisStoredResult.class), anyString(), anyLong(), anyInt(),
                    anyBoolean(), anyString(), anyString(), anyString(), any(OutputStream.class));
            threads.add(start(this::reportQuietly));
            threads.add(start(this::reportQuietly));
            assertTrue(firstTwoIn.await(10, TimeUnit.SECONDS), "two reports are made at once");

            // A third waits for a slot, and is interrupted while it waits.
            Thread waiter = start(this::reportQuietly);
            threads.add(waiter);
            awaitWaiting(waiter);
            waiter.interrupt();
            waiter.join(10_000);
            assertFalse(waiter.isAlive(), "the interrupted request ends");

            // The first two finish.
            finish.countDown();
            for (Thread t : threads.subList(0, 2)) t.join(10_000);

            // Two more can still be made at once.
            CountDownLatch nextTwoIn = new CountDownLatch(2);
            CountDownLatch nextFinish = new CountDownLatch(1);
            doAnswer(invocation -> {
                nextTwoIn.countDown();
                nextFinish.await(10, TimeUnit.SECONDS);
                return null;
            }).when(analysisReport).create(any(AnalysisStoredResult.class), anyString(), anyLong(), anyInt(),
                    anyBoolean(), anyString(), anyString(), anyString(), any(OutputStream.class));
            threads.add(start(this::reportQuietly));
            threads.add(start(this::reportQuietly));
            boolean both = nextTwoIn.await(5, TimeUnit.SECONDS);
            nextFinish.countDown();
            assertTrue(both, "after an interrupted wait, two reports are still made at once");
        } finally {
            finish.countDown();
            for (Thread t : threads) t.join(15_000);
        }
    }

    private void reportQuietly() {
        try {
            report(new MockHttpServletResponse());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Thread start(Runnable runnable) {
        Thread thread = new Thread(runnable, "report-test");
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    private static void awaitWaiting(Thread thread) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 10_000;
        while (thread.getState() != Thread.State.WAITING) {
            assertTrue(System.currentTimeMillis() < deadline, "the third request waits for a slot");
            Thread.sleep(10);
        }
    }
}
