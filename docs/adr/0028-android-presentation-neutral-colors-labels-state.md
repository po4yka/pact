<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-028: Android presentation: neutral window colors, labels, and private screen state

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

The Android application shows trust states and private data. The window, the labels, and the screen state MUST NOT show a wrong color, a wrong label, or a private value that the user did not expect. DESIGN.md §2.1, §9.3, and §10.3 state the neutral scheme. The details of its implementation are below.

## Decision

- The fixed neutral window colors of `values/colors.xml` equal the background (`Neutral98`) and the primary (`Neutral40`) of the light scheme in `PactColorScheme.kt`. The colors of `values-night/colors.xml` equal the background (`Neutral6`) and the primary (`Neutral80`) of the dark scheme. The window then has the same colors before and after Compose draws.
- The window theme sets the primary colors explicitly, because `DeviceDefault` sets them to the background tone.
- `PactColorScheme.kt` sets each role explicitly, because a role that is not set gets the purple baseline color of Material 3. Each role except the error roles is a gray without chroma. Without chroma, the tone is the CIE L* value of the gray. Wallpaper colors cannot change the scheme, so it never gets a green or a red tone that looks like a trust status. The primary, secondary, and tertiary roles are the same gray, so Pact has no accent color. The error roles are the Material 3 baseline red of the Compose library. They are not status colors. The owner approved the values (DESIGN.md §10.3).
- The icon of `ContactHeader` and the symbol of `StatusView` have no content description of their own. The name follows the icon, and the label carries the meaning of the status, so a screen reader reads the text once.
- The label mappings of the About feature are exhaustive and have no `else` branch. A new value in the Rust core is then a compile error in the label code, not a wrong label.
- `VaultScreen` collects its state with a minimum active state of `CREATED`, so the collector stays active while the screen is stopped. A locked screen then drops its private label before the system takes the snapshot of the screen.
- `VaultScreen` provides no `SaveableStateRegistry`. The vault screen state stays out of the saved Activity state and the navigation state, because the saved state can go to disk (PLATFORM-STACK.md §3.5).
- The tests of `PromptHostLifecycleTest` and `ScreenProtectionTest` do not call `visible` and do not attach the window, so no screen calls the Rust core in those tests.

## Consequences

- A change of a color of `PactColorScheme.kt` MUST change the two `colors.xml` files in the same change, and the reverse.
- A new status or enum value from Rust MUST get a label in the same change, because the build fails without it.
- A new element that shows private text MUST NOT use `rememberSaveable` or other saved state.
- A reviewer checks that an icon next to a text label has no second description.

## Code

- `apps/android/app/src/main/res/values/colors.xml` and `apps/android/app/src/main/res/values-night/colors.xml`: the fixed neutral window colors.
- `apps/android/app/src/main/res/values/themes.xml`: the primary colors of the window theme.
- `apps/android/core/designsystem/src/main/kotlin/dev/po4yka/pact/core/designsystem/PactColorScheme.kt`: the roles of the scheme.
- `apps/android/core/designsystem/src/main/kotlin/dev/po4yka/pact/core/designsystem/ContactHeader.kt`: the icon of the header.
- `apps/android/core/designsystem/src/main/kotlin/dev/po4yka/pact/core/designsystem/StatusView.kt`: the status symbol.
- `apps/android/feature/about/src/main/kotlin/dev/po4yka/pact/feature/about/Labels.kt`: the exhaustive label mappings.
- `apps/android/feature/vault/src/main/kotlin/dev/po4yka/pact/feature/vault/VaultScreen.kt`: the state collector and the saved state.
- `apps/android/app/src/test/kotlin/dev/po4yka/pact/PromptHostLifecycleTest.kt` and `apps/android/app/src/test/kotlin/dev/po4yka/pact/ScreenProtectionTest.kt`: tests without a Rust call.
