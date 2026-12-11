ALTER TABLE purchase_orders
    DROP INDEX uk_purchase_orders_order_number;

ALTER TABLE purchase_orders
    ADD CONSTRAINT uk_purchase_orders_organization_order_number
        UNIQUE (organization_id, order_number);
