# AI-USAGE.md

## Tool used

Claude (Sonnet 5), conversational chat interface — not Claude Code / agentic
mode. I worked through this assignment interactively: pasted real error
output and real source code into the chat, and used it as a reviewer /
pairing partner rather than an autonomous code generator.

## What I used AI for

**Build/environment troubleshooting.** The zip didn't include the platform's
real parent POM or the `formwork-base-tenant` sibling module. I used AI to
diagnose each Maven error message and figure out what was actually missing
vs. what I was doing wrong (wrong working directory, wrong Java version,
etc.). I made the final call on how to fix it (which parent to substitute,
which dependencies to add) after understanding the reasoning, not by copying
a suggestion blind.

**Bug identification in unfamiliar code.** I pointed AI at the AWS SNS
gateway, the cost pipeline, and the provider gateways per the brief's own
hint, and asked it to help me find issues. It surfaced:
- the AWS SNS `URLEncoder` vs RFC 3986 encoding mismatch (SigV4 signature
  breaks on any message with a space)
- Vonage only checking the first segment's delivery status
- the hardcoded `"EUR"` currency next to rate values that look USD-scaled
- the missing idempotency guard that would matter once retry/failover ships

I did not accept these at face value — for each one I asked *why*, had it
walk me through the exact mechanism against the real code (not a paraphrase),
and cross-checked claims myself where I could (e.g. grepping for actual call
sites of `SmsCostService` and `RetryProperties` myself to confirm "never
called" wasn't just an assumption from the model).

**Domain knowledge I didn't have.** I don't have deep GSM-7/UCS-2/SMS
segmentation knowledge memorized, so I asked AI to explain the real character
set and length thresholds (160/153 GSM-7, 70/67 UCS-2) rather than trust a
generated number blindly. I then had it show me the actual AWS SigV4
RFC 3986 divergence with a concrete before/after example (`Hello+world` vs
`Hello%20world`) so I could verify the claim myself rather than take
"it's wrong" on faith.

**Scaffolding/drafting.** AI drafted the `SegmentCalculator` utility, the
three tenant-module stub classes, and the first pass of `REVIEW.md` and
`README.md`.

## Where AI was wrong or needed correction

- My first pass at removing `formwork-base-tenant` as "unused" was wrong —
  I only caught this when the actual `mvn` build failed with real compiler
  errors referencing it. The lesson: don't trust a static analysis claim
  ("this dependency is unused") without running the build to confirm it.
- The stub classes for the missing tenant module (`TenantScopedEntity`,
  `FlywayModuleSupport`, `TenantBaseAutoConfiguration`) are explicit
  reconstructions inferred only from call sites — not a claim about what the
  real platform module does. I kept them intentionally minimal rather than
  let AI pad them with plausible-but-unverified extra fields/behavior.
- The GSM-7 character table and extended-character list in
  `SegmentCalculator` were AI-generated and **not independently verified
  against the GSM 03.38 spec** by me — I'm flagging this as a known risk
  rather than presenting it as fully verified. If this ships, it needs a
  second pass against the real spec, since a subtly wrong alphabet here
  silently reintroduces a billing bug in a different shape.

## What I wrote / decided myself

- Which findings made the final 8 in `REVIEW.md`, and their severity ranking.
- Which 3 fixes to prioritize given the time-box, and the decision to defer
  [fill in: e.g. full retry/failover, or tenant-aware provider selection] to
  Part 3 scope-down rather than attempt everything.
- Package placement decisions (e.g. `util/SegmentCalculator.java` vs.
  `provider/`) based on reasoning about cohesion with the existing module
  structure, not a default AI suggestion I accepted without a second option.
- All final line-number references and code verification in `REVIEW.md` —
  re-checked against the actual file contents after edits, since line numbers
  shift as code changes and I didn't want to submit stale references.

## Net assessment

AI was most useful as a fast, patient explainer of unfamiliar mechanisms
(SigV4 signing rules, SMS segmentation, Spring autoconfiguration ordering)
and as a first-draft generator for boilerplate (stubs, utility code, doc
structure). It was least reliable when making claims about the codebase
without me forcing a grep/build to confirm them, and on domain facts (the
GSM-7 table) that I have not independently verified line-by-line. I can
explain the mechanism of every finding in `REVIEW.md` without notes; where
I'm less confident (the segment-calculation character table specifically),
I've said so above rather than presenting it as more solid than it is.