---
type: llm
focus: trace
weight: 1
---

auth.ts sends an `Authorization: Bearer <idToken>` header with a token from getIdToken() obtained per request, not user.uid
