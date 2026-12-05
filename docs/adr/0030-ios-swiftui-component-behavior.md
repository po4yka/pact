<!-- SPDX-License-Identifier: MPL-2.0 -->

# ADR-030: SwiftUI component behavior: loading, labels, identity, and capture state

- Status: Accepted
- Date: 2026-12-04
- Register: [ARCHITECTURE.md §20](../ARCHITECTURE.md#20-architecture-decision-register)

## Context

The shared SwiftUI components and the About screen make small choices that code alone does not explain. Each choice has a reason that a later change can break without a compile error. The privacy cover itself is in ARCHITECTURE.md §13.8 and DESIGN.md. This record keeps the choices around it.

## Decision

- The About screen loads its data in a `task`. The task starts when the screen appears and when the user asks again. SwiftUI cancels it when the screen goes away. A return to a screen that has its data does not load the data again.
- The About screen shows a note about the profiles. The note is true only if the core reports each profile as a candidate. A change that lets the core report a frozen profile MUST change the note.
- Each label `switch` over a value of the Rust core is exhaustive and has no `default` case. A new value in the core is then a compile error in the label code, not a wrong label.
- A section header sets a secondary foreground style, and the hierarchical `.primary` style then resolves to it. `ContactHeader` uses fixed label colors, so the name stays readable.
- A section header can change the case of its text. `ContactHeader` turns this off, so a name and a device name show as the user wrote them.
- `FactList` identifies a row by its position. The facts are an immutable list whose order is its meaning. A status view has no state that a change of identity could lose.
- `StatusView` draws each layer of the symbol with the content color. This is the color whose contrast is tested (DESIGN.md §2.1, §9.2).
- At a large text size, `LabeledContent` puts the value below the title. `TermsRow` makes a wrapped value start at the leading edge.
- `SceneCaptureObserver` reads the capture trait from the window scene. Out of a window, the trait has no value, so the state is unknown. The first value comes from the window scene and is known.
- An unknown capture state does not mean a capture. The privacy cover does not say that the screen is recorded when the state is unknown.
- `SensitiveTextEntry` uses the same conditions as the privacy cover. Before the observer reports, the capture state is unknown, so the field is disabled.
- A test of a view that needs a window scene runs inside the application (`PactTests/SceneCaptureObserverTests.swift`), not in the package tests of `PactDesign`.
- In `AboutFlowUITests`, the element that has the focus first is read before the first move.

## Consequences

- A reviewer of a new label function checks that it has no `default` case.
- A reviewer of a new section header checks the foreground style and the text case.
- A new component that depends on the capture state MUST treat "unknown" as its own state.
- The note on the About screen and the profile status of the core MUST stay in step.

## Code

- `apps/ios/Packages/PactAbout/Sources/PactAbout/AboutScreen.swift`: the load task and the profile note.
- `apps/ios/Packages/PactAbout/Sources/PactAbout/Labels.swift`: the exhaustive label switches.
- `apps/ios/Packages/PactDesign/Sources/PactDesign/ContactHeader.swift`: the foreground style and the text case of a header.
- `apps/ios/Packages/PactDesign/Sources/PactDesign/FactList.swift`: the identity of a row.
- `apps/ios/Packages/PactDesign/Sources/PactDesign/StatusView.swift`: the symbol layer color.
- `apps/ios/Packages/PactDesign/Sources/PactDesign/TermsRow.swift`: the wrapped value alignment.
- `apps/ios/Packages/PactDesign/Sources/PactDesign/PrivacyCover.swift`: the unknown capture state.
- `apps/ios/Packages/PactDesign/Sources/PactDesign/SceneCaptureObserver.swift`: the unknown state out of a window.
- `apps/ios/Packages/PactDesign/Sources/PactDesign/SensitiveTextEntry.swift`: the disabled field before the first report.
- `apps/ios/Packages/PactDesign/Tests/PactDesignTests/PrivacyCoverTests.swift`: the pointer to the in-application test.
- `apps/ios/PactTests/SceneCaptureObserverTests.swift`: the known first value.
- `apps/ios/PactUITests/AboutFlowUITests.swift`: the first-focus read.
