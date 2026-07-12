# Code Review — formwork-channel-sms

Reviewed the module end-to-end, with focus on the AWS SNS gateway, the cost
pipeline, and the test suite, per the assignment brief. 8 findings below,
ordered by severity. Findings marked **[FIXED]** were addressed as part of
Part 2; see the referenced commits for the failing-test-first proof.

---

## 1. AWS SNS: incorrect URL encoding breaks request signing for any message with a space

- **Severity:** Critical (production incident) **[FIXED]**
- **Location:** `provider/AwsSnsSmsGateway.java:120-121` (encode method), used at line 58 to build the signed query string, which includes the `Message` param (line 48, `message.body()`)
- **Mechanism:** `encode()` uses `URLEncoder.encode()`, which implements HTML form encoding, not the RFC 3986 percent-encoding AWS Signature Version 4 requires. A space becomes `+` under `URLEncoder`, but AWS's servers independently recompute the signature using RFC-3986 rules, where a space must be `%20`. The two encodings diverge the moment the message body contains a space, `*`, or `~`.
- **Impact:** AWS rejects the request with `SignatureDoesNotMatch`. Since almost every real SMS body contains a space, this means **every send through AWS SNS fails in production**, unless it was only ever tested with single-word messages.
- **Fix:** Post-process `URLEncoder`'s output to match RFC 3986: replace `+` with `%20`, `*` with `%2A`, and un-escape `%7E` back to `~`.

## 2. Cost recording is fully implemented but never invoked

- **Severity:** Critical (production incident — silent revenue loss) **[FIXED]**
- **Location:** `cost/SmsCostService.java:38` (`recordCost` method) — never called from `api/SmsChannelService.java`'s `sendSms()`
- **Mechanism:** `SmsChannelService.sendSms()` calls `gateway.send(message)` and returns the result directly. It never calls `SmsCostService.recordCost(...)`. Grepping every call site of `SmsCostService` in `src/main` shows no reference outside the class's own declaration.
- **Impact:** Every SMS ever sent through this module is billed **€0** to the tenant, regardless of provider, volume, or segment count — a silent, complete revenue gap that would only surface during finance reconciliation, long after the fact.
- **Fix:** Inject `SmsCostService` into `SmsChannelService` and call `recordCost(message.tenantId(), message.to(), result)` after a successful send.

## 3. Segment count hardcoded to 1 for 3 of 5 providers, causing systematic under-billing

- **Severity:** Critical (production incident — silent revenue loss) **[FIXED]**
- **Location:** `provider/AwsSnsSmsGateway.java:100`, `provider/BudgetSmsGateway.java:40`, `provider/MessageBirdSmsGateway.java:48` — all return `SmsResult.success(id, PROVIDER, 1)` unconditionally
- **Mechanism:** SMS is billed per-segment; a message over 160 GSM-7 characters (or 70 UCS-2 characters) splits into multiple provider-billed segments. Three of five gateways hardcode segment count to `1` regardless of message length, while Twilio and Vonage correctly read/derive the real count from their provider responses.
- **Impact:** Any multi-segment message sent through AWS SNS, BudgetSMS, or MessageBird is under-billed to the tenant, compounding silently with volume — a growing gap between what tenants are charged and what the underlying providers actually bill.
- **Fix:** Added a shared `SegmentCalculator` utility implementing GSM-7/UCS-2 detection and the 160/153 and 70/67 character thresholds, used by all three affected gateways in place of the hardcoded `1`.

## 4. Vonage gateway reports full success on partial multi-segment failure

- **Severity:** High (production incident — inaccurate delivery status + billing)
- **Location:** `provider/VonageSmsGateway.java:51-56`
- **Mechanism:** Vonage's API returns one entry in `messages[]` per SMS segment when a message splits into multiple parts. The code only inspects `messages.getFirst()`'s status (line 51-53), but reports success using `messages.size()` as the segment count (line 56) regardless of whether later segments in the array actually succeeded.
- **Impact:** If segment 1 of a 3-part message succeeds but segments 2-3 fail (rate limiting, provider-side partial failures), the code returns `SmsResult.success(...)` for the whole message and bills the tenant for 3 successful segments, while 1-2 never delivered.
- **Fix:** Iterate all entries in `messages[]`; only return success if every entry's status is `"0"`. Otherwise return failure (or a partial-result type, if the delivery-status model is extended to support it).

## 5. `SmsResult.cost` is a dead, unreconciled duplicate of `SmsCostService`'s calculation

- **Severity:** Medium (design defect / latent trap) **[FIXED — field removed]**
- **Location:** `api/SmsResult.java` (`cost` field in the `success()` factory, always `null`) vs. `cost/SmsCostService.java:38-51` (independently computes cost from `ProviderRateRegistry`, never reads `result.cost()`)
- **Mechanism:** Two disconnected sources of truth for the same fact exist: a `cost` field on the provider response (meant to hold a provider-reported real price, but never populated by any of the five gateways) and `SmsCostService`'s own rate-table-based estimate, which never reads the former. Nothing reconciles or even acknowledges both exist.
- **Impact:** Not a crash today since `cost` is always `null`, but a landmine — a future engineer who wires a real provider-reported cost into `result.cost()` will find it silently ignored by the recording pipeline, since `recordCost` never looks at it.
- **Fix:** Removed the `cost` field from `SmsResult`; `SmsCostService` remains the single source of truth for cost.

## 6. Cost is recorded with a hardcoded `"EUR"` currency regardless of provider/country

- **Severity:** High (production incident — incorrect financial ledger data)
- **Location:** `cost/SmsCostService.java:57`
- **Mechanism:** `entity.setCurrency("EUR")` is unconditional, but `ProviderRateRegistry`'s seeded US rates (e.g. Twilio/US ≈ 0.0079, Vonage/US ≈ 0.0068, AWS SNS/US ≈ 0.0065) are at the order of magnitude of USD cents per segment, not EUR — real US SMS pricing is quoted in USD.
- **Impact:** Cost records for US-routed (and likely other non-EUR) traffic are tagged with the wrong currency, corrupting downstream financial reconciliation without any error or warning.
- **Fix:** Store currency per rate-table entry (extend `ProviderRateRegistry` to carry a currency alongside each rate), and derive `entity.setCurrency(...)` from that instead of hardcoding.

## 7. No idempotency guard on cost recording (and none on send), risking double-billing under retry

- **Severity:** Medium-High (latent, becomes production-critical once retry/failover ships)
- **Location:** `cost/SmsCostService.java:38` (`recordCost`), `api/SmsChannelService.java` (`sendSms`)
- **Mechanism:** `recordCost` inserts a new `SmsCostEntity` unconditionally on every call, with no check against an existing record for the same `messageId`. Harmless today only because nothing calls it more than once per send. The assignment explicitly asks for retry/failover to be added — the moment a send is retried after an ambiguous timeout (request may have actually succeeded upstream), a naive retry can both re-send the SMS and double-record its cost.
- **Impact:** Double-billing tenants and/or duplicate SMS delivery once retry logic exists, unless guarded now.
- **Fix:** Add a unique DB constraint on `(message_id, provider)` in `sms_cost_record` via Flyway migration, plus an application-level check-before-insert with graceful handling of the resulting constraint violation on a race. For send-level dedup, use `SmsMessage.referenceId()` (currently unused) as a caller-supplied idempotency key with its own lookup table.

## 8. Silent fallback to default country code and rate, with no observability

- **Severity:** Low
- **Location:** `cost/SmsCostService.java:99` and `:111` (`extractCountryCode` returns `"XX"`), `cost/ProviderRateRegistry.java:16,39` (`DEFAULT_RATE` fallback)
- **Mechanism:** Any phone number not matching a known dial-code prefix falls through to `"XX"`, which then misses the rate table entirely and silently lands on the global `0.07` default rate — with no log or metric emitted.
- **Impact:** If tenants send to a country not covered by the rate table, cost is silently mis-estimated with no visibility into how often this happens or which countries are affected.
- **Fix:** Add a `log.warn(...)` (or a metric/counter) whenever `extractCountryCode` returns `"XX"` or `getRate` falls back to `DEFAULT_RATE`, so the gap is observable rather than silent.