-- Multi-store database foundation (issue #57).
--
-- Introduces businesses, stores, and store-scoped user memberships without
-- touching existing business data. Existing single-store installations are
-- migrated to one default business and one default store; existing ADMIN
-- accounts become business owners of the default store and existing CASHIER
-- accounts keep cashier access there.
--
-- Product, inventory, sales, returns, discounts, and settings rows stay
-- untouched here. Their store associations are introduced by follow-up
-- multi-store issues (#61 and #62), so current single-store workflows keep
-- working unchanged during this foundational migration.

CREATE TABLE businesses (
    id            BIGSERIAL PRIMARY KEY,
    name          VARCHAR(255) NOT NULL,
    owner_user_id BIGINT REFERENCES app_users(id),
    created_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at    TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT chk_business_name_not_blank
        CHECK (LENGTH(TRIM(name)) > 0)
);

CREATE INDEX idx_businesses_owner_user_id
    ON businesses(owner_user_id);

CREATE TABLE stores (
    id          BIGSERIAL PRIMARY KEY,
    business_id BIGINT       NOT NULL REFERENCES businesses(id),
    name        VARCHAR(255) NOT NULL,
    code        VARCHAR(50)  NOT NULL,
    address     TEXT,
    phone       VARCHAR(20),
    active      BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at  TIMESTAMP    NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_stores_business_code UNIQUE (business_id, code),
    CONSTRAINT chk_store_name_not_blank
        CHECK (LENGTH(TRIM(name)) > 0),
    CONSTRAINT chk_store_code_not_blank
        CHECK (LENGTH(TRIM(code)) > 0)
);

CREATE INDEX idx_stores_business_id_active
    ON stores(business_id, active);

CREATE TABLE store_memberships (
    id         BIGSERIAL PRIMARY KEY,
    user_id    BIGINT      NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    store_id   BIGINT      NOT NULL REFERENCES stores(id) ON DELETE CASCADE,
    role       VARCHAR(30) NOT NULL,
    created_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    updated_at TIMESTAMP   NOT NULL DEFAULT CURRENT_TIMESTAMP,
    CONSTRAINT uq_store_memberships_user_store UNIQUE (user_id, store_id),
    CONSTRAINT chk_store_membership_role
        CHECK (role IN ('BUSINESS_OWNER', 'STORE_ADMIN', 'CASHIER', 'STOCKER'))
);

CREATE INDEX idx_store_memberships_store_id
    ON store_memberships(store_id);

CREATE INDEX idx_store_memberships_store_role
    ON store_memberships(store_id, role);

-- Seed the default business from the existing single-store settings row.
-- The first ADMIN becomes the owner when one already exists; the column
-- stays nullable for fresh databases where AdminSeeder runs after Flyway.
INSERT INTO businesses (name, owner_user_id)
SELECT
    COALESCE(
        (SELECT NULLIF(TRIM(shop_name), '')
         FROM store_settings
         ORDER BY id
         LIMIT 1),
        'RetailFlow'
    ),
    (SELECT id
     FROM app_users
     WHERE role = 'ADMIN'
     ORDER BY id
     LIMIT 1);

-- Seed the default store under that business, preserving the existing shop
-- identity details. The code is fixed so future migrations and lookups can
-- reliably find the migrated store.
INSERT INTO stores (business_id, name, code, address, phone, active)
SELECT
    b.id,
    COALESCE(
        (SELECT NULLIF(TRIM(shop_name), '')
         FROM store_settings
         ORDER BY id
         LIMIT 1),
        'Default Store'
    ),
    'DEFAULT',
    (SELECT address
     FROM store_settings
     ORDER BY id
     LIMIT 1),
    (SELECT phone
     FROM store_settings
     ORDER BY id
     LIMIT 1),
    TRUE
FROM businesses b
ORDER BY b.id
LIMIT 1;

-- Preserve existing account access by assigning every current user a role
-- on the default store. ADMIN accounts retain administrative access as
-- business owners; CASHIER accounts remain cashiers.
INSERT INTO store_memberships (user_id, store_id, role)
SELECT
    u.id,
    s.id,
    CASE
        WHEN u.role = 'ADMIN' THEN 'BUSINESS_OWNER'
        ELSE 'CASHIER'
    END
FROM app_users u
CROSS JOIN (
    SELECT id
    FROM stores
    ORDER BY id
    LIMIT 1
) s;
