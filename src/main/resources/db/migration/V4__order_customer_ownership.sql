ALTER TABLE public.orders
    ADD COLUMN IF NOT EXISTS customer_id varchar(64);

CREATE INDEX IF NOT EXISTS orders_customer_id_idx
    ON public.orders (customer_id);
