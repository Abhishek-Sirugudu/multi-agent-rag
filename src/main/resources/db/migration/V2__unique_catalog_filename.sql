-- Deduplicate any existing catalog rows with the same file_name, keeping the most recently indexed.
DELETE FROM public.rag_document_catalog a
USING public.rag_document_catalog b
WHERE a.file_name = b.file_name
  AND (
    a.indexed_at < b.indexed_at
    OR (a.indexed_at = b.indexed_at AND a.document_id::text < b.document_id::text)
  );

ALTER TABLE public.rag_document_catalog
    DROP CONSTRAINT IF EXISTS uk_rag_doc_catalog_file_type;

ALTER TABLE public.rag_document_catalog
    ADD CONSTRAINT uk_rag_doc_catalog_file_name UNIQUE (file_name);

ALTER TABLE public.rag_document_catalog
    ADD COLUMN IF NOT EXISTS chunk_count integer NOT NULL DEFAULT 0;
