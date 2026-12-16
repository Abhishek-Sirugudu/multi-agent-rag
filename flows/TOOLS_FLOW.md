# Tools Flow: getOrderTracking

```mermaid
flowchart TD
    A[Client GET or POST /order-tracking] --> B[LLMOrderTrackingController validates & sanitizes]
    B --> C[LLMOrderTrackingService with principal customerId]
    C --> D[LLM calls tool getOrderByNumber]
    D --> E[OrderService lookup + ownership check]
    E --> F{Authorized & found?}
    F -->|Yes| G[Return coarse order summary to LLM]
    F -->|No| H[Return not-found without leaking existence]
    G --> I[LLM formats response]
    H --> I
    I --> J[Controller returns response]
```
