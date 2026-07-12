# ADR 0001: Wire cost recording synchronously into the send path

## Status
Accepted

## Context

`SmsCostService.recordCost(...)` was fully implemented — entity, repository,
rate lookup, PII masking — but never invoked anywhere in the send path.
`SmsChannelService.sendSms()` called the gateway and returned the result
directly, with no cost recording at all (see REVIEW.md, finding #2). Every
SMS sent through this module was billed €0 to tenants.

This needed fixing, but there was a real design choice in *how*: synchronous
(inline, same call as the send) vs asynchronous (fire-and-forget, e.g. via
an event or a separate thread/queue).

## Decision

Call `costService.recordCost(...)` synchronously, immediately after a
successful `gateway.send(message)` call, within `SmsChannelService.sendSms()`.

## Alternatives considered

**Asynchronous recording (event-driven or separate thread).**
Would decouple cost recording from the request/response latency of sending
an SMS, and a slow or failing cost-recording write wouldn't block the caller.
Rejected for now because: (a) it introduces a real risk of silent data loss —
if the async path fails and isn't itself retried/monitored, we're back to the
exact €0-billing bug this fix was meant to close, just relocated; (b) it adds
meaningful complexity (a queue, or Spring's `@Async` plus its own error
handling and testing surface) that the time-box didn't allow me to build and
test properly; (c) SMS sending here is already a synchronous, blocking call
(`.block()` is used throughout the gateways), so cost recording being
synchronous too is consistent with the module's existing concurrency model
rather than introducing a new one.

**Recording before the send, optimistically.**
Rejected — you'd record cost for sends that never actually happen (e.g. the
gateway call fails), overbilling tenants for undelivered messages.

## Consequences

- Cost recording failure and SMS-send failure are coupled unless explicitly
  separated: `recordCost` must not be allowed to fail the overall `sendSms()`
  call, since the SMS already went out — a cost-recording exception should be
  caught and logged, not propagated, so it can't mask a successful send.
- This adds cost-recording latency directly to the request path. Given SMS
  sending is already synchronous end-to-end, this is a marginal addition, not
  a new bottleneck class.
- Revisit if send volume grows to a point where cost-recording latency or
  write contention becomes measurable — async with a durable retry/dead-letter
  path would be the natural next step, but wasn't justified for this module's
  current scale within this assignment's scope.
