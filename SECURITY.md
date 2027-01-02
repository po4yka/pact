<!-- SPDX-License-Identifier: MPL-2.0 -->

# Security policy

## Report a vulnerability

Use the private form of GitHub: [Report a vulnerability](https://github.com/po4yka/pact/security/advisories/new). Do not open a public issue, pull request or discussion for a vulnerability.

Include:

- the commit or the version of the build, and the platform;
- the steps, or a test, that show the problem;
- what an attacker needs, and what the attacker gets.

Use test data only. Do not include private keys, archives, emergency copies or the data of another person.

## Scope

The report can be about the Rust core, the iOS and Android applications, the protocol documents, or the build and its dependencies. The trial exchange is in scope.

Pact is not released for production, and there is no version with long-term support. Fixes go to `main`.

Read the known limits first: the [threat model](protocol/threat-model/README.md) and the [release readiness](docs/RELEASE-READINESS.md). A report that a known limit has a larger effect than these documents say is useful.

## After the report

The maintainer answers in the private report and agrees with you on the date of the publication. There is no fixed time for an answer and no payment for a report.
