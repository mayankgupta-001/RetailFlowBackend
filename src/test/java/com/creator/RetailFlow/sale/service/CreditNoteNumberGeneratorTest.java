package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.sale.entity.CreditNoteCounter;
import com.creator.RetailFlow.sale.repository.CreditNoteCounterRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.LocalDate;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class CreditNoteNumberGeneratorTest {

    @Mock
    private CreditNoteCounterRepository counterRepository;

    @InjectMocks
    private CreditNoteNumberGenerator generator;

    @Test
    void firstCreditNoteOfFinancialYearStartsAtOne() {

        when(counterRepository.findFirstByOrderByIdAsc())
                .thenReturn(Optional.of(counter("26-27", 0)));

        assertThat(generator.next(LocalDate.of(2026, 4, 1)))
                .isEqualTo("CN-26-27-0001");
    }

    @Test
    void incrementsTheSerial() {

        when(counterRepository.findFirstByOrderByIdAsc())
                .thenReturn(Optional.of(counter("26-27", 41)));

        assertThat(generator.next(LocalDate.of(2026, 8, 15)))
                .isEqualTo("CN-26-27-0042");
    }

    @Test
    void serialIsSavedBack() {

        when(counterRepository.findFirstByOrderByIdAsc())
                .thenReturn(Optional.of(counter("26-27", 41)));

        generator.next(LocalDate.of(2026, 8, 15));

        ArgumentCaptor<CreditNoteCounter> saved =
                ArgumentCaptor.forClass(CreditNoteCounter.class);

        verify(counterRepository).save(saved.capture());

        assertThat(saved.getValue().getLastNumber()).isEqualTo(42);
        assertThat(saved.getValue().getFinancialYear()).isEqualTo("26-27");
    }

    @Test
    void newFinancialYearRestartsTheSeries() {

        when(counterRepository.findFirstByOrderByIdAsc())
                .thenReturn(Optional.of(counter("25-26", 1180)));

        assertThat(generator.next(LocalDate.of(2026, 4, 1)))
                .isEqualTo("CN-26-27-0001");
    }

    @Test
    void marchStillBelongsToThePreviousFinancialYear() {

        assertThat(InvoiceNumberGenerator.financialYearOf(
                LocalDate.of(2027, 3, 31)
        )).isEqualTo("26-27");

        assertThat(InvoiceNumberGenerator.financialYearOf(
                LocalDate.of(2027, 4, 1)
        )).isEqualTo("27-28");
    }

    @Test
    void createsTheCounterWhenTheTableIsEmpty() {

        when(counterRepository.findFirstByOrderByIdAsc())
                .thenReturn(Optional.empty());

        assertThat(generator.next(LocalDate.of(2026, 5, 10)))
                .isEqualTo("CN-26-27-0001");

        ArgumentCaptor<CreditNoteCounter> saved =
                ArgumentCaptor.forClass(CreditNoteCounter.class);

        verify(counterRepository).save(saved.capture());

        assertThat(saved.getValue().getId())
                .isEqualTo(CreditNoteCounter.SINGLETON_ID);
        assertThat(saved.getValue().getLastNumber()).isEqualTo(1);
    }

    @Test
    void serialsAreZeroPadded() {

        assertThat(CreditNoteNumberGenerator.format("26-27", 7))
                .isEqualTo("CN-26-27-0007");

        assertThat(CreditNoteNumberGenerator.format("26-27", 12_345))
                .isEqualTo("CN-26-27-12345");
    }

    @Test
    void numbersAreUrlSafe() {

        String number = CreditNoteNumberGenerator.format("26-27", 1);

        assertThat(number).doesNotContain("/");
        assertThat(number).matches("[A-Z0-9-]+");
    }

    private static CreditNoteCounter counter(
            String financialYear,
            long lastNumber
    ) {
        CreditNoteCounter counter = new CreditNoteCounter();

        counter.setId(CreditNoteCounter.SINGLETON_ID);
        counter.setFinancialYear(financialYear);
        counter.setLastNumber(lastNumber);

        return counter;
    }
}
