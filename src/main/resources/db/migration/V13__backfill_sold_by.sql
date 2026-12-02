-- Attribute the sales that predate cashier tracking.
--
-- When these invoices were rung up the store had a single administrator,
-- so they belong to that account instead of sitting in an unnamed
-- bucket forever. The username is resolved from app_users rather than
-- hard-coded, so a deployment with a different ADMIN_USERNAME still
-- resolves to its own administrator.
--
-- Only rows without an owner are touched, so this never rewrites a sale
-- that already knows its cashier. If no admin account exists the EXISTS
-- guard keeps the statement a no-op.
UPDATE sales
SET sold_by = (
    SELECT username
    FROM app_users
    WHERE role = 'ADMIN'
    ORDER BY id
    LIMIT 1
)
WHERE sold_by IS NULL
  AND EXISTS (
      SELECT 1
      FROM app_users
      WHERE role = 'ADMIN'
  );
