package com.autoservice.report;

import com.autoservice.repository.ServiceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ReportControllerTest {
    @Test void templateFailureReturnsJson500WithoutPdfAttachment() throws Exception {
        var service = mock(DocumentService.class);
        when(service.quote(any())).thenThrow(new ReportFailure(new IllegalStateException("broken template")));
        var mvc = MockMvcBuilders.standaloneSetup(new ReportController(service, mock(ServiceRepository.class), PdfReportsTest.settings()))
                .setControllerAdvice(new ReportErrors()).build();
        mvc.perform(post("/api/reports/quote.pdf").contentType("application/json").content("{\"serviceIds\":[1]}"))
                .andExpect(status().isInternalServerError()).andExpect(content().contentTypeCompatibleWith("application/json"))
                .andExpect(header().doesNotExist("Content-Disposition"));
    }
    @Test void endpointsSendPdfBytesAndStableDocumentId() throws Exception {
        var service = mock(DocumentService.class);
        byte[] bytes = "%PDF-example".getBytes();
        when(service.quote(any())).thenReturn(bytes); when(service.catalog()).thenReturn(bytes);
        when(service.confirmation(any(), any())).thenReturn(new DocumentService.Saved("doc", bytes));
        when(service.read("doc")).thenReturn(new DocumentService.Saved("doc", bytes));
        var mvc = MockMvcBuilders.standaloneSetup(new ReportController(service, mock(ServiceRepository.class), PdfReportsTest.settings())).build();
        mvc.perform(post("/api/reports/quote.pdf").contentType("application/json").content("{\"serviceIds\":[1]}"))
                .andExpect(status().isOk()).andExpect(content().contentType("application/pdf")).andExpect(content().bytes(bytes));
        mvc.perform(post("/api/documents").header("Idempotency-Key", "key").contentType("application/json").content("{\"serviceIds\":[1]}"))
                .andExpect(status().isOk()).andExpect(header().string("X-Document-Id", "doc"));
        mvc.perform(get("/api/documents/doc")).andExpect(status().isOk()).andExpect(content().bytes(bytes));
        mvc.perform(get("/api/admin/reports/catalog.pdf")).andExpect(status().isOk()).andExpect(content().bytes(bytes));
        mvc.perform(post("/api/reports/quote.pdf").contentType("application/json").content("{\"serviceIds\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test void csvUsesBoundedPagesAndPreservesUtf8() throws Exception {
        var repository = mock(ServiceRepository.class);
        var item = PdfReportsTest.item("Українська послуга");
        when(repository.findByIdGreaterThanOrderByIdAsc(eq(0L), any())).thenReturn(java.util.List.of(item));
        when(repository.findByIdGreaterThanOrderByIdAsc(eq(1L), any())).thenReturn(java.util.List.of());
        var controller = new ReportController(mock(DocumentService.class), repository, PdfReportsTest.settings());
        var result = controller.csv();
        var output = new java.io.ByteArrayOutputStream(); result.getBody().writeTo(output);
        org.assertj.core.api.Assertions.assertThat(result.getHeaders().getContentType().getCharset()).isEqualTo(java.nio.charset.StandardCharsets.UTF_8);
        org.assertj.core.api.Assertions.assertThat(output.toString(java.nio.charset.StandardCharsets.UTF_8)).contains("Українська послуга");
        verify(repository).findByIdGreaterThanOrderByIdAsc(eq(0L), eq(org.springframework.data.domain.PageRequest.of(0, 2)));
        verify(repository).findByIdGreaterThanOrderByIdAsc(eq(1L), any());
    }
}
