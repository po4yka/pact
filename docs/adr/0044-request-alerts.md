<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-044: Private request alerts

- Status: Candidate for [trial builds](0039-persistent-requests.md). The release gates do not change.
- Date: 2026-12-19
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Local alerts

The user can allow notifications in the saved directory. The operating system controls permission. After a new incoming request passes verification and the journal commits it, the app can show **New Pact request** in the system language. An import failure, a reply, a restored review and a second look at a request do not create an alert. An alert opens the app through its usual access checks. It carries no contact, terms, capsule, request identifier, decision action or count by default. The [optional trial count](../USER-GUIDE.md#notifications-and-history) uses a separate Android channel or the iOS app icon. Permission denial does not affect the exchange.

Android uses a local channel and an immutable launch intent. It has no remote sender. The iOS trial can also use a [CloudKit query subscription](https://developer.apple.com/documentation/cloudkit/ckquerysubscription.md) in a separately provisioned build.

## Optional iPhone path

Each direction starts off. Pair the phones in person first. On the receiving phone, read the disclosure, select the other device by fingerprint and enable alerts. A subscription requires iCloud and permission to show notifications. Show the code privately to that person only after the subscription is saved. On the sending phone, select the receiving phone and scan its screen in person. Repeat with the roles reversed only to enable the other direction.

Rust generates a separate random 32-byte tag for each subscription. The code is `pact-alert1:<side>:<relationship>:<tag>`. Each byte string uses 64 lower-case hexadecimal digits. Side 1 means that the receiving device ID is lexicographically smaller than the sending device ID. Side 0 means the reverse. The scan checks the relationship and direction to prevent a mix-up. A code is an invitation to send alerts. It is not a credential or a proof of identity.

The sender keeps the invitation and the subscribed phone keeps the subscription ID. The app stores these settings with the iCloud user record ID in a device-only, passcode-protected Keychain item. The sender also keeps the time of the last attempt for each relationship. The recovery archive excludes these settings and times. A new account cannot use a previous account's settings. A local revocation removes the destination and queues removal of the subscription when the directory refreshes.

After a new outgoing request commits, check the sending account and ask Rust to check the active relationship, direction and exact pending packet again. Check the current preference and limit attempts to one per direction per minute, even after a restart or a new scan. A retry of the capsule does not send another alert. An alert can precede delivery, arrive late, arrive more than once or fail. A notification does not cause the app to fetch or accept a request. Carry the capsule separately.

## Service data and deletion

Use the public database of `iCloud.dev.po4yka.pact`. The record type is `PactAlert`. The only application field is `tag`, a queryable string. Use an independent random record name. A subscription matches equality on this field and fires on creation only. Its alert uses the main bundle key `PactNewRequest` and has no requested record fields.

Apple can see the accounts, times and tags. Other app users can see the public tags and system metadata, including the [creator record ID](https://developer.apple.com/documentation/cloudkit/ckrecord/creatoruserrecordid.md). A user with a tag can cause unwanted alerts. Anyone who can read successive records can correlate activity. The sender requests deletion after the save. Keep pending record and subscription IDs for another attempt after failure or interruption. Retry on launch, directory refresh or user request. Each queue is bounded. Reserve space to remove each active subscription while offline. A full queue stops new operations of that kind. Deletion needs the original account and a connection. Uninstalling the app can leave public records or subscriptions behind.

To rotate a tag, stop receiving and create a new subscription. Ask the sender to disable the old destination and scan the new code. Stopping a subscription cannot remotely erase a scanned code or stop a sender from writing the old tag. A new pairing has a different relationship.

## Device acceptance

Use two provisioned iPhones and separate test iCloud accounts. Check opt-in in each direction, the exact public fields, delivery in English and Russian, account change, failed removal, restart, rotation, lock and revocation. Test offline exchange with alerts off. On Android check permission denial, channel settings and the notification tap on a locked phone. On both platforms import the same capsule through two carriers. Check that only a newly committed request can produce a local alert.
