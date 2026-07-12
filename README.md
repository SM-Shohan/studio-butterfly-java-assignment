# formwork-channel-sms — Review & Fixes

## What this is

A Spring Boot library module (not a standalone app — no controller layer,
consumed as a Java API/autoconfiguration starter by other services in the
platform) that sends SMS through five providers (Twilio, Vonage, MessageBird,
BudgetSMS, AWS SNS) behind a common `SmsGateway` interface, and records
per-tenant cost.

## How to build / run tests

```bash
cd formwork-channel-sms
mvn clean test
```

Requires JDK 21+ (bumped from the original module's implied Java 17 — see
Assumptions below).

## What I changed

See `REVIEW.md` for the full list of 8 findings. Fixed and proven with
failing-then-passing tests (see git log for the red→green commit pairs):

1. Wired `SmsCostService.recordCost(...)` into `SmsChannelService.sendSms()` —
   cost was fully implemented but never called, so every SMS was billed €0.
2. Removed the dead, unreconciled `cost` field from `SmsResult` —
   `SmsCostService` is now the single source of truth for cost.
3. Fixed `VonageSmsGateway` to check every segment's delivery status, not just
   the first, before reporting success.
4. Replaced hardcoded `segments = 1` in `AwsSnsSmsGateway`, `BudgetSmsGateway`,
   and `MessageBirdSmsGateway` with a shared `SegmentCalculator` utility
   (`util/SegmentCalculator.java`) implementing GSM-7/UCS-2 detection and the
   real 160/153 and 70/67 character thresholds.

[Add here whether you also fixed the AWS SNS URL-encoding bug (finding #1) —
if yes, describe it the same way; if not, say so explicitly and why you
scoped it out given the time-box.]

[Add here whichever Part 3 items you implemented — e.g. tenant-aware provider
selection, retry/failover, or the honest WireMock integration test — with the
same one-paragraph rationale.]

## Assumptions

- The zip did not include `formwork-parent` (the platform's real parent POM)
  or the `formwork-base-tenant` sibling module. I reconstructed only the
  minimal surface area needed to compile: `TenantBaseAutoConfiguration`,
  `TenantScopedEntity`, and `FlywayModuleSupport`, each inferred strictly from
  their call sites in this module, not from a guess at the real platform
  module's full behavior. See comments in each stub file.
- Bumped Java from 17 to 21, since `VonageSmsGateway` uses
  `List.getFirst()`, a Java 21 (`SequencedCollection`) method already present
  in the original code.
- Replaced the missing parent with the public `spring-boot-starter-parent`
  to restore dependency version management, and added `postgresql` (runtime)
  and `h2` (test) dependencies needed for Flyway/JPA to run standalone.
- [Add: which currency the US rates in `ProviderRateRegistry` are assumed to
  actually be, if you changed finding #6, and any other assumption you made.]

## What I intentionally did not complete, and why

Given the 6-8 hour time-box, I prioritized [Part 1 review + fixing the 3
highest-severity, most defensible findings] over [breadth across all of
Part 3]. Specifically I did not implement:

- [List whichever Part 3 items you skipped — tenant-aware provider selection /
  retry+failover / the WireMock integration test — with a one-line reason
  each, e.g. "Retry/failover needs careful design around which failures are
  safely retryable (network timeout vs. confirmed-invalid-number); I judged
  a half-implemented version riskier than a well-reasoned deferral — see
  finding #7 in REVIEW.md for the idempotency risk this interacts with."]

With another week I would: [1-2 sentences — e.g. implement provider-reported
cost reconciliation against the rate-table estimate, add real delivery-status
webhooks instead of trusting the synchronous API response alone, etc.]

## AI use

See `AI-USAGE.md`.