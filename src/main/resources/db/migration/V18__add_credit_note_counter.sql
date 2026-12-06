-- Credit-note numbering.
--
-- Credit notes used to borrow the invoice number: CN-INV-26-27-0001-1.
-- That ties the credit note's identity to the sale and resets a
-- per-invoice serial, which is not a consecutive document series.
--
-- New format: CN-26-27-0001 (document type, financial year, serial).
-- The serial is consecutive per financial year and independent of the
-- invoice. The application restarts it at 1 on April 1, so this table
-- never needs another migration when the year rolls over.
--
-- Existing credit notes keep their old numbers: renumbering an issued
-- document would break every reprint and reference to it.
CREATE TABLE credit_note_counter (
    id             BIGINT PRIMARY KEY,
    financial_year VARCHAR(7) NOT NULL,
    last_number    BIGINT     NOT NULL DEFAULT 0,

    -- One row only. A second counter row would hand out duplicate
    -- serials, so the database refuses it outright.
    CONSTRAINT chk_credit_note_counter_single_row CHECK (id = 1),
    CONSTRAINT chk_credit_note_counter_non_negative CHECK (last_number >= 0)
);

-- Seed the current financial year (April 1 to March 31) so the first
-- approval after this migration only has to bump the row.
INSERT INTO credit_note_counter (id, financial_year, last_number)
VALUES (
    1,
    CASE
        WHEN EXTRACT(MONTH FROM CURRENT_DATE) >= 4
            THEN to_char(CURRENT_DATE, 'YY')
                 || '-'
                 || to_char(CURRENT_DATE + INTERVAL '1 year', 'YY')
        ELSE to_char(CURRENT_DATE - INTERVAL '1 year', 'YY')
                 || '-'
                 || to_char(CURRENT_DATE, 'YY')
    END,
    0
);
