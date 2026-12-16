# Combined Route Flow

```mermaid
flowchart TD
    A[Client POST /agent/query<br/>query includes policy + order question] --> B[AgentController validates & sanitizes]
    B --> C[AgentOrchestratorService.process]
    C --> D[Extract order number from query<br/>pattern: ORD-\d{4,}]
    D --> E[AgentClassificationService classify route + intent]
    E --> F{Route == COMBINED}
    F -->|No| X[Dispatch to other route handler]
    F -->|Yes| G[CombinedRouteHandler.handle]

    G --> H{orderNumber present?}
    H -->|No| H1[Return error:<br/>Please include valid order number]
    H -->|Yes| I[OrderService.getOrderByNumber with ownership check]

    I --> J{Order lookup valid?}
    J -->|No| J1[Return not-found / 404]
    J -->|Yes| K[Fetch policy context via<br/>RAGQueryService.fetchRelevantContextWithAgentIntent]

    K --> K1[Resolve documentType from intent + allowedRoles]
    K1 --> K2[Retrieve topK context chunks via FilterExpressionBuilder]
    K2 --> K3{Context found?}
    K3 -->|No| K4[Use fallback context text]
    K3 -->|Yes| K5[Format context with MetadataMode.NONE]

    K4 --> L[Build delimited synthesis prompt<br/>USER_QUESTION + ORDER_FACTS + POLICY_CONTEXT]
    K5 --> L
    L --> M[MultiModelProviderService.executeWithTimeout]
    M --> N[LLM generates combined answer]
    N --> O[Return AgentQueryResponse success=true route=COMBINED with sources]
```
