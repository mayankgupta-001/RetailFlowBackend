package com.creator.RetailFlow.sale.service;

import com.creator.RetailFlow.sale.entity.CreditNoteCounter;
import com.creator.RetailFlow.sale.repository.CreditNoteCounterRepository;
import org.springframework.stereotype.Component;

import java.time.LocalDate;

/*
 * Credit-note numbers: CN-<FY>-<serial>, e.g. CN-26-27-0001.
 *
 * A separate series from invoices. The serial is consecutive per
 * financial year and independent of the invoice the return belongs to,
 * which is what a credit note needs for its own audit trail.
 *
 * Hyphens keep the number URL- and filename-safe, and the format stays
 * well inside the 16-character GST limit.
 */
@Component
public class CreditNoteNumberGenerator {

    private final CreditNoteCounterRepository counterRepository;

    public CreditNoteNumberGenerator(
            CreditNoteCounterRepository counterRepository
    ) {
        this.counterRepository = counterRepository;
    }

    public String next() {
        return next(LocalDate.now());
    }

    public String next(LocalDate date) {

        String financialYear = InvoiceNumberGenerator.financialYearOf(date);

        CreditNoteCounter counter = counterRepository
                .findFirstByOrderByIdAsc()
                .orElseGet(() -> newCounter(financialYear));

        if (!financialYear.equals(counter.getFinancialYear())) {
            // April 1: start the new year's series at 1.
            counter.setFinancialYear(financialYear);
            counter.setLastNumber(0);
        }

        counter.setLastNumber(counter.getLastNumber() + 1);
        counterRepository.save(counter);

        return format(financialYear, counter.getLastNumber());
    }

    private CreditNoteCounter newCounter(String financialYear) {
        CreditNoteCounter counter = new CreditNoteCounter();
        counter.setId(CreditNoteCounter.SINGLETON_ID);
        counter.setFinancialYear(financialYear);
        counter.setLastNumber(0);
        return counter;
    }

    static String format(String financialYear, long serial) {
        // 4 digits minimum; grows only if a year is ever that busy.
        return "CN-" + financialYear + "-" + String.format("%04d", serial);
    }
}
