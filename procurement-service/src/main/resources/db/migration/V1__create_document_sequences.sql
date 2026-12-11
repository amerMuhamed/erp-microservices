CREATE TABLE IF NOT EXISTS document_sequences (
    id BIGINT NOT NULL AUTO_INCREMENT,
    organization_id BIGINT NOT NULL,
    document_type VARCHAR(50) NOT NULL,
    fiscal_year INT NOT NULL,
    last_number BIGINT NOT NULL,
    PRIMARY KEY (id),
    CONSTRAINT uk_document_sequences_scope
        UNIQUE (organization_id, document_type, fiscal_year)
) ENGINE = InnoDB;

ALTER TABLE purchase_orders
    MODIFY COLUMN order_number VARCHAR(50) NULL;
