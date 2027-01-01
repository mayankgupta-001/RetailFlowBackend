-- Restore the demo write switch.
--
-- V19 created demo_control for the earlier demo feature, and V20 dropped
-- it when that feature was reverted. The new demo mode is opt-in and
-- manual-only: this table holds the owner's pause/resume switch, while
-- business data is cleared only when the owner explicitly resets it.
--
-- The row is deliberately outside the business data reset, so pausing
-- editing survives a manual reset and an application restart.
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
