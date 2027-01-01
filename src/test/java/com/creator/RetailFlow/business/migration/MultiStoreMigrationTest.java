package com.creator.RetailFlow.business.migration;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/*
 * Runs the real V23 Flyway migration against an H2 schema that represents
 * an existing single-store installation at V22. Flyway baselines the
 * schema at V22 so it applies V23 directly without running the older
 * PostgreSQL-specific migrations (notably V7's pg_trgm extension).
 */
class MultiStoreMigrationTest {

    @Test
    void migratesLegacyDataToDefaultStoreAndPreservesExistingRows()
            throws Exception {

        String url = "jdbc:h2:mem:multi_store_migration_legacy;"
                + "MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            createLegacySchema(connection);
            seedLegacyData(connection);
        }

        migrateToV23(url);

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            Statement statement = connection.createStatement();

            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM businesses")).isEqualTo(1L);
            assertThat(singleString(statement,
                    "SELECT name FROM businesses")).isEqualTo("Legacy Shop");
            assertThat(singleLong(statement,
                    "SELECT owner_user_id FROM businesses")).isEqualTo(1L);

            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM stores")).isEqualTo(1L);
            assertThat(singleString(statement,
                    "SELECT b.name FROM stores s "
                            + "JOIN businesses b ON b.id = s.business_id"))
                    .isEqualTo("Legacy Shop");
            assertThat(singleString(statement,
                    "SELECT code FROM stores")).isEqualTo("DEFAULT");
            assertThat(singleString(statement,
                    "SELECT address FROM stores")).isEqualTo("12 Main Street");
            assertThat(singleString(statement,
                    "SELECT phone FROM stores")).isEqualTo("9876543210");
            assertThat(singleBoolean(statement,
                    "SELECT active FROM stores")).isTrue();

            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM store_memberships")).isEqualTo(3L);
            assertThat(singleString(statement,
                    "SELECT role FROM store_memberships WHERE user_id = 1"))
                    .isEqualTo("BUSINESS_OWNER");
            assertThat(singleString(statement,
                    "SELECT role FROM store_memberships WHERE user_id = 2"))
                    .isEqualTo("BUSINESS_OWNER");
            assertThat(singleString(statement,
                    "SELECT role FROM store_memberships WHERE user_id = 3"))
                    .isEqualTo("CASHIER");
            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM store_memberships m "
                            + "JOIN stores s ON s.id = m.store_id "
                            + "WHERE s.code = 'DEFAULT'"))
                    .isEqualTo(3L);

            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM app_users")).isEqualTo(3L);
            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM products")).isEqualTo(1L);
            assertThat(singleLong(statement,
                    "SELECT stock FROM products WHERE id = 1")).isEqualTo(12L);
            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM inventory_logs")).isEqualTo(1L);
            assertThat(singleString(statement,
                    "SELECT invoice_number FROM sales WHERE id = 1"))
                    .isEqualTo("INV-1");
            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM sale_returns")).isEqualTo(1L);
            assertThat(singleString(statement,
                    "SELECT name FROM discounts WHERE id = 1"))
                    .isEqualTo("Diwali");
            assertThat(singleString(statement,
                    "SELECT shop_name FROM store_settings WHERE id = 1"))
                    .isEqualTo("Legacy Shop");

            statement.executeUpdate(
                    "INSERT INTO businesses (id, name) VALUES (2, 'Other Shop')"
            );
            statement.executeUpdate(
                    "INSERT INTO stores (business_id, name, code) "
                            + "VALUES (2, 'Other Main', 'DEFAULT')"
            );

            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO stores (business_id, name, code) "
                            + "VALUES (1, 'Duplicate Main', 'DEFAULT')"
            )).isInstanceOf(SQLException.class);

            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO store_memberships (user_id, store_id, role) "
                            + "VALUES (1, 1, 'STORE_ADMIN')"
            )).isInstanceOf(SQLException.class);

            assertThatThrownBy(() -> statement.executeUpdate(
                    "UPDATE store_memberships SET role = 'MANAGER' "
                            + "WHERE user_id = 3"
            )).isInstanceOf(SQLException.class);
        }
    }

    @Test
    void migratesLegacyStockAndInventoryLogsToDefaultStore() throws Exception {

        String url = "jdbc:h2:mem:multi_store_migration_v24;"
                + "MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            createLegacySchema(connection);
            seedLegacyData(connection);
        }

        migrateTo(url, "24");

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            Statement statement = connection.createStatement();

            long businessId = singleLong(statement,
                    "SELECT id FROM businesses");
            long storeId = singleLong(statement,
                    "SELECT id FROM stores");

            assertThat(singleLong(statement,
                    "SELECT business_id FROM products WHERE id = 1"))
                    .isEqualTo(businessId);

            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM store_inventory")).isEqualTo(1L);
            assertThat(singleLong(statement,
                    "SELECT store_id FROM store_inventory "
                            + "WHERE product_id = 1"))
                    .isEqualTo(storeId);
            assertThat(singleLong(statement,
                    "SELECT stock FROM store_inventory "
                            + "WHERE product_id = 1"))
                    .isEqualTo(12L);

            // The legacy column and its check constraint are gone.
            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM INFORMATION_SCHEMA.COLUMNS "
                            + "WHERE TABLE_NAME = 'PRODUCTS' "
                            + "AND COLUMN_NAME = 'STOCK'"))
                    .isZero();
            assertThatThrownBy(() -> statement.executeQuery(
                    "SELECT stock FROM products"))
                    .isInstanceOf(SQLException.class);

            assertThat(singleLong(statement,
                    "SELECT store_id FROM inventory_logs WHERE id = 1"))
                    .isEqualTo(storeId);

            // One stock row per store+product, non-negative stock only,
            // and products/logs must belong to a business/store.
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO store_inventory (store_id, product_id, stock) "
                            + "VALUES (1, 1, 5)"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO store_inventory (store_id, product_id, stock) "
                            + "SELECT id, 1, -1 FROM stores"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO inventory_logs (product_id, type, quantity) "
                            + "VALUES (1, 'STOCK_IN', 1)"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO products (name, barcode) "
                            + "VALUES ('No Business', 'BC-NOBUS')"))
                    .isInstanceOf(SQLException.class);

            // A second store starts with no stock row, so it naturally
            // reads as zero without affecting the default store.
            statement.executeUpdate(
                    "INSERT INTO stores (business_id, name, code) "
                            + "VALUES (1, 'Branch', 'BRANCH')"
            );
            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM store_inventory "
                            + "WHERE product_id = 1"))
                    .isEqualTo(1L);
        }
    }

    @Test
    void migratesLegacySalesAndReturnsToDefaultStore() throws Exception {

        String url = "jdbc:h2:mem:multi_store_migration_v25;"
                + "MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            createLegacySchema(connection);
            seedLegacyData(connection);
        }

        migrateTo(url, "25");

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            Statement statement = connection.createStatement();

            long businessId = singleLong(statement,
                    "SELECT id FROM businesses");
            long storeId = singleLong(statement,
                    "SELECT id FROM stores");
            long saleStoreId = singleLong(statement,
                    "SELECT store_id FROM sales WHERE id = 1");
            long returnStoreId = singleLong(statement,
                    "SELECT store_id FROM sale_returns WHERE id = 1");

            assertThat(saleStoreId).isEqualTo(storeId);
            assertThat(returnStoreId).isEqualTo(storeId);

            // Existing invoice and return rows are preserved by the backfill.
            assertThat(singleString(statement,
                    "SELECT invoice_number FROM sales WHERE id = 1"))
                    .isEqualTo("INV-1");
            assertThat(singleString(statement,
                    "SELECT return_number FROM sale_returns WHERE id = 1"))
                    .isEqualTo("RR-INV-1-1");

            // Store associations are mandatory and enforced by foreign keys.
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO sales ("
                            + "invoice_number, subtotal, total, payment_method"
                            + ") VALUES ('INV-NO-STORE', 10.00, 10.00, 'CASH')"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO sale_returns (return_number) "
                            + "VALUES ('RR-NO-STORE')"))
                    .isInstanceOf(SQLException.class);
            assertThatThrownBy(() -> statement.executeUpdate(
                    "INSERT INTO sales ("
                            + "invoice_number, subtotal, total, payment_method, "
                            + "store_id) VALUES "
                            + "('INV-BAD-STORE', 10.00, 10.00, 'CASH', 999999)"))
                    .isInstanceOf(SQLException.class);

            // A second store can own its own sales independently while the
            // historical sale stays attached to the default store.
            statement.executeUpdate(
                    "INSERT INTO stores (business_id, name, code) "
                            + "VALUES (" + businessId + ", 'Branch', 'BRANCH')"
            );
            long branchStoreId = singleLong(statement,
                    "SELECT id FROM stores WHERE code = 'BRANCH'");
            statement.executeUpdate(
                    "INSERT INTO sales ("
                            + "invoice_number, subtotal, total, payment_method, "
                            + "store_id) VALUES "
                            + "('INV-BRANCH-1', 10.00, 10.00, 'CASH', "
                            + branchStoreId + ")"
            );
            assertThat(singleLong(statement,
                    "SELECT store_id FROM sales WHERE invoice_number = 'INV-BRANCH-1'"))
                    .isEqualTo(branchStoreId);
        }
    }

    @Test
    void createsFallbackDefaultRowsWhenLegacyTablesAreEmpty() throws Exception {

        String url = "jdbc:h2:mem:multi_store_migration_empty;"
                + "MODE=PostgreSQL;DB_CLOSE_DELAY=-1";

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            createLegacySchema(connection);
        }

        migrateToV23(url);

        try (Connection connection = DriverManager.getConnection(url, "sa", "")) {
            Statement statement = connection.createStatement();

            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM businesses")).isEqualTo(1L);
            assertThat(singleString(statement,
                    "SELECT name FROM businesses")).isEqualTo("RetailFlow");
            assertThat(singleString(statement,
                    "SELECT CAST(owner_user_id AS VARCHAR) FROM businesses"))
                    .isEqualTo(null);
            assertThat(singleString(statement,
                    "SELECT name FROM stores")).isEqualTo("Default Store");
            assertThat(singleString(statement,
                    "SELECT code FROM stores")).isEqualTo("DEFAULT");
            assertThat(singleLong(statement,
                    "SELECT COUNT(*) FROM store_memberships")).isEqualTo(0L);
        }
    }

    private void migrateToV23(String url) {
        migrateTo(url, "23");
    }

    private void migrateTo(String url, String target) {

        Flyway flyway = Flyway.configure()
                .dataSource(url, "sa", "")
                .locations("classpath:db/migration")
                .baselineOnMigrate(true)
                .baselineVersion("22")
                .target(target)
                .load();

        flyway.migrate();
    }

    private void createLegacySchema(Connection connection) throws SQLException {

        try (Statement statement = connection.createStatement()) {
            statement.execute("""
                    CREATE TABLE app_users (
                        id            BIGSERIAL PRIMARY KEY,
                        username      VARCHAR(255) NOT NULL UNIQUE,
                        password_hash VARCHAR(255) NOT NULL,
                        role          VARCHAR(50) NOT NULL
                            CHECK (role IN ('ADMIN', 'CASHIER'))
                    )
                    """);
            statement.execute("""
                    CREATE TABLE store_settings (
                        id         BIGSERIAL PRIMARY KEY,
                        shop_name  VARCHAR(255) NOT NULL,
                        address    TEXT,
                        phone      VARCHAR(20),
                        state_code VARCHAR(2),
                        gstin      VARCHAR(15),
                        updated_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            statement.execute("""
                    CREATE TABLE products (
                        id      BIGSERIAL PRIMARY KEY,
                        name    VARCHAR(255) NOT NULL,
                        barcode VARCHAR(100) NOT NULL UNIQUE,
                        stock   INTEGER      NOT NULL DEFAULT 0
                    )
                    """);
            statement.execute("""
                    CREATE TABLE inventory_logs (
                        id         BIGSERIAL PRIMARY KEY,
                        product_id BIGINT       NOT NULL,
                        type       VARCHAR(30)  NOT NULL,
                        quantity   INTEGER      NOT NULL
                    )
                    """);
            statement.execute("""
                    CREATE TABLE sales (
                        id             BIGSERIAL PRIMARY KEY,
                        invoice_number VARCHAR(255) NOT NULL UNIQUE,
                        subtotal       NUMERIC(12, 2) NOT NULL,
                        total          NUMERIC(12, 2) NOT NULL,
                        payment_method VARCHAR(50)   NOT NULL,
                        created_at     TIMESTAMP NOT NULL
                            DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            statement.execute("""
                    CREATE TABLE sale_returns (
                        id            BIGSERIAL PRIMARY KEY,
                        return_number VARCHAR(64) NOT NULL UNIQUE,
                        sale_id       BIGINT,
                        created_at    TIMESTAMP NOT NULL
                            DEFAULT CURRENT_TIMESTAMP
                    )
                    """);
            statement.execute("""
                    CREATE TABLE discounts (
                        id     BIGSERIAL PRIMARY KEY,
                        name   VARCHAR(255) NOT NULL,
                        active BOOLEAN      NOT NULL DEFAULT TRUE
                    )
                    """);
        }
    }

    private void seedLegacyData(Connection connection) throws SQLException {

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO app_users (id, username, password_hash, role)
                    VALUES
                        (1, 'admin', 'hash-1', 'ADMIN'),
                        (2, 'second-admin', 'hash-2', 'ADMIN'),
                        (3, 'priya', 'hash-3', 'CASHIER')
                    """);
            statement.executeUpdate("""
                    INSERT INTO store_settings (
                        id, shop_name, address, phone, state_code, gstin
                    ) VALUES (
                        1, 'Legacy Shop', '12 Main Street', '9876543210',
                        '19', '19AABCU9603R1ZM'
                    )
                    """);
            statement.executeUpdate("""
                    INSERT INTO products (id, name, barcode, stock)
                    VALUES (1, 'Coffee', 'BC-COFFEE', 12)
                    """);
            statement.executeUpdate("""
                    INSERT INTO inventory_logs (
                        id, product_id, type, quantity
                    ) VALUES (1, 1, 'STOCK_IN', 12)
                    """);
            statement.executeUpdate("""
                    INSERT INTO sales (
                        id, invoice_number, subtotal, total, payment_method
                    ) VALUES (1, 'INV-1', 118.00, 118.00, 'CASH')
                    """);
            statement.executeUpdate("""
                    INSERT INTO sale_returns (id, return_number, sale_id)
                    VALUES (1, 'RR-INV-1-1', 1)
                    """);
            statement.executeUpdate("""
                    INSERT INTO discounts (id, name, active)
                    VALUES (1, 'Diwali', TRUE)
                    """);
        }
    }

    private long singleLong(Statement statement, String sql)
            throws SQLException {

        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getLong(1);
        }
    }

    private String singleString(Statement statement, String sql)
            throws SQLException {

        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getString(1);
        }
    }

    private boolean singleBoolean(Statement statement, String sql)
            throws SQLException {

        try (ResultSet result = statement.executeQuery(sql)) {
            result.next();
            return result.getBoolean(1);
        }
    }
}
