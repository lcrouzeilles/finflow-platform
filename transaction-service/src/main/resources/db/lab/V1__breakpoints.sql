-- Lab schema, migrated by LabSchema only when the lab profile is active.
-- A row exists only for a breakpoint that is switched away from its fixed
-- (production) value; deleting every row resets the lab.
CREATE TABLE breakpoints (
    id         VARCHAR(100) PRIMARY KEY,
    value      VARCHAR(100) NOT NULL,
    updated_at TIMESTAMPTZ  NOT NULL DEFAULT now()
);
