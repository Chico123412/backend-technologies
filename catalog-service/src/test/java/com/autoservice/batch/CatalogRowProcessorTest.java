package com.autoservice.batch;

import com.autoservice.entity.ServiceItem;
import com.autoservice.repository.ServiceRepository;
import jakarta.validation.Validation;
import org.junit.jupiter.api.Test;
import java.math.BigDecimal;
import java.util.Optional;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class CatalogRowProcessorTest {
    @Test
    void createsUpdatesAndFiltersWithoutWritingInProcessor() {
        ServiceRepository repository = mock(ServiceRepository.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var processor = new CatalogRowProcessor(repository, factory.getValidator(), "services.csv");
            when(repository.findByCode("oil")).thenReturn(Optional.empty());
            var row = new CatalogRow(2, "oil", "Олива", "Заміна", "100.00", "30");
            var created = processor.process(row).entity();
            assertThat(created.getCode()).isEqualTo("oil");
            assertThat(created.getImportSource()).isEqualTo("services.csv");
            when(repository.findByCode("oil")).thenReturn(Optional.of(created));
            assertThat(processor.process(row)).isNull();
            assertThat(processor.process(new CatalogRow(3, "oil", "Олива", "Заміна", "150", "30")).entity().getPrice())
                    .isEqualByComparingTo("150");
            verify(repository, never()).save(any());
        }
    }
    @Test
    void validatesNumbersCodeAndExistingDomainRulesBeforeChangingEntity() {
        var repository = mock(ServiceRepository.class);
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            var processor = new CatalogRowProcessor(repository, factory.getValidator(), "file.csv");
            for (var row : java.util.List.of(
                    new CatalogRow(2, "../bad", "Огляд", "", "100", "30"),
                    new CatalogRow(3, "code", "Огляд", "", "invalid", "30"),
                    new CatalogRow(4, "code", "Огляд", "", "100", "90"),
                    new CatalogRow(5, "code", "Огляд", "", "-1", "30"))) {
                assertThatThrownBy(() -> processor.process(row)).isInstanceOf(InvalidCatalogRow.class)
                        .hasFieldOrPropertyWithValue("line", row.line());
            }
            verifyNoInteractions(repository);
        }
    }
}
