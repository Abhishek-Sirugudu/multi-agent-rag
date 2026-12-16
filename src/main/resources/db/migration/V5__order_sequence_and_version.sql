CREATE SEQUENCE IF NOT EXISTS public.order_number_seq
    START WITH 1
    INCREMENT BY 1;

SELECT setval(
    'public.order_number_seq',
    GREATEST(
        COALESCE(
            (SELECT MAX(CAST(SUBSTRING(order_number FROM 5) AS bigint))
             FROM public.orders
             WHERE order_number ~ '^ORD-[0-9]+$'),
            0
        ),
        1
    ),
    EXISTS (SELECT 1 FROM public.orders WHERE order_number ~ '^ORD-[0-9]+$')
);

ALTER TABLE public.orders
    ADD COLUMN IF NOT EXISTS version bigint NOT NULL DEFAULT 0;
