-- An analyst may receive a plan even if its region had no sales in the preceding period.
ALTER TABLE regional_plans
    DROP CHECK ck_plan_sales_snapshot,
    ADD CONSTRAINT ck_plan_history_snapshot CHECK (
        (sales_submitted_at IS NULL AND sales_shipment_count IS NULL AND sales_revenue IS NULL)
        OR (sales_submitted_at IS NOT NULL AND sales_shipment_count IS NOT NULL AND sales_revenue IS NOT NULL
            AND ((sales_shipment_count = 0 AND sales_revenue = 0)
                OR (sales_shipment_count > 0 AND sales_revenue >= 0)))
    );
