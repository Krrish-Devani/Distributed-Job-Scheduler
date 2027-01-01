# ADR 0003: API documentation generated from the code with springdoc

## Status
Accepted

## Context
The dashboard (Phase 8) needs a typed API client, and anyone reading the project needs to see
the endpoints without reading the controllers. A hand-written spec would drift from the code.

## Decision
- Use `springdoc-openapi-starter-webmvc-ui` (version 2.8.9, set in the parent POM because Spring
  Boot does not manage it). It builds the OpenAPI 3 spec from the controllers, the DTO records and
  their Bean Validation annotations, and serves it at `/v3/api-docs` with Swagger UI at
  `/swagger-ui.html`.
- Keep the annotations small: a tag per controller, a summary per operation, and the error status
  codes that operation can return. The shape of an error is described once, in the API
  description, because every error is the same RFC 7807 problem response.
- An integration test reads the served spec and checks that every endpoint, the success status
  codes and the required request fields are present, so the spec cannot silently lose an endpoint.

## Consequences
- The spec is always in step with the code. Phase 8 can generate the TypeScript client from it.
- Swagger UI and the spec are open on every replica. Phase 10 (security pass) decides whether to
  protect or switch them off outside local development.
- One more runtime dependency to keep up to date with Spring Boot upgrades.
