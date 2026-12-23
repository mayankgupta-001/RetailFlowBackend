-- Demo mode control.
--
-- A single row records whether non-owner accounts may write to the
-- workspace. The deployed demo account is a full ADMIN, so the owner
-- administrator needs a server-side kill switch that does not depend on
-- the frontend hiding buttons: the demo write guard checks this row on
-- every mutating request.
--
-- The row is deliberately outside the business data reset, so pausing
-- demo editing survives a data reset and an application restart.
CREATE TABLE demo_control (
    id             BIGINT PRIMARY KEY,
    writes_enabled BOOLEAN   NOT NULL DEFAULT TRUE,
    updated_at     TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_by     VARCHAR(100),

    -- One row only. A second control row would make "is editing on?"
    -- ambiguous, so the database refuses it outright.
    CONSTRAINT chk_demo_control_single_row CHECK (id = 1)
);

INSERT INTO demo_control (id, writes_enabled, updated_at, updated_by)
VALUES (1, TRUE, CURRENT_TIMESTAMP, 'system');
