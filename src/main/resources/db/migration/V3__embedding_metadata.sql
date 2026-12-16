ALTER TABLE public.rag_document_catalog
    ADD COLUMN IF NOT EXISTS embedding_model varchar(100),
    ADD COLUMN IF NOT EXISTS embedding_dimensions integer;
