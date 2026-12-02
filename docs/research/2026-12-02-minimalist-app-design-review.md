<!-- SPDX-License-Identifier: MPL-2.0 -->

# Pact: review of the interface design of minimalist applications

- **Date:** 2 December 2026
- **Subject:** the applications that the blog [Digital Minimalist](https://www.digitalminimalist.com/) reviews
- **Status:** research notes. This document does not change the specification. [DESIGN.md](../DESIGN.md) uses the findings.

## Scope and method

Digital Minimalist is a blog and an application directory. The directory lists about 115 third-party applications. This review covers the 15 applications that have their own article, the visual design of the site, and the real screens of two applications.

The sources:

1. The article and the directory page of each of the 15 applications.
2. The computed styles and screenshots of the site, captured in a browser on 2 December 2026.
3. The screens of One Sec and Opal in the Appllama library of application screens.

The review did not read the remaining directory entries. The iPhone guide of the site loads its content with a script, so the review did not read it. The articles give few visual details for Mononote, Zerocam, Matter, and Theine.

## Visual design of the site

| Property | Observed value |
| --- | --- |
| Platform | Framer |
| Font | Inter and Inter Variable; headings at weight 400 with negative letter spacing |
| Colors | Black, white, and grays only (`#000000`, `#3D3D3D`, `#545454`, `#707070`, `#F7F7F7`); no accent color |
| Controls | Black pill buttons; corner radii of 10, 12, 20, and 26 px |
| Layout | Content width up to 1200 px; a grid of two or three cards; each application icon is centered on a light gray card |
| Section headings | A black phrase with a period, then a gray continuation |

## Patterns of intervention

| Pattern | Applications | Mechanism |
| --- | --- | --- |
| Pause before an action | One Sec, Opal | A full-screen view opens before the selected application. It asks if the user wants to continue. The purpose is a decision, not a ban |
| Cost to unlock | Pushr | Screen Time blocks the selected applications until the user does a set number of push-ups. The camera counts them |
| Hard lock | SelfControl | The user cannot end a block before its timer ends, also after a restart or a deletion of the application |
| Physical gesture | Flip Phone | A focus session starts when the phone is face down and ends when it is face up. The motion sensors detect this |
| Fewer visual stimuli | Dumb Phone, Minimalist Phone, Before Launcher | A text list replaces the icons, the badges, and the color. The author states that text attracts less attention than an image |
| One function | Mononote, Zerocam, Neuecast, Theine | One note, one shutter button, a text episode screen, one menu bar switch |
| System surfaces | Mononote, Theine | The note is a Live Activity on the Lock Screen and in the Dynamic Island. Input goes through Shortcuts, without a launch of the application |
| Extra step as a filter | Play | The user saves a video from the YouTube share sheet and watches it later from their own library, without the recommendations |

## Screens in Appllama

- **One Sec.** Light appearance. Background `#FFFFFF` and `#F2F2F6`, one muted violet accent (`#6D6BD4`). The empty state has one illustration and one action. A bottom sheet configures a block: duration chips, a schedule row, a strict-block switch, and a start button.
- **Opal.** Dark appearance. Background `#000000`, dark green surfaces (`#101816`, `#1F2B26`), mint accents (`#83C7B2`, `#9BD87A`). The home screen shows a rendered gem and a score. The application has streaks, rewards, and a leaderboard with friends. The onboarding has 29 screens.

The author of the blog recommends Opal, but criticizes its blocked-app screen: it has too much text and too much branding.

## Findings

1. **Friction as a function.** The applications add a pause, a wait, or a physical action only at the point of a decision.
2. **An empty intervention screen.** The intervention screen has one question and one decision, and no marketing. Clutter on this screen is the main criticism in the articles.
3. **Monochrome and text.** Removal of color, icons, and badges decreases the attraction of the screen.
4. **System surfaces.** The applications put the main information on the Lock Screen, in widgets, and in shortcuts, so the user opens the application less often.
5. **One task for each application.** The articles present a missing function as a property, not as a defect.
6. **Calm text.** No urgency, no exclamation marks. The tone is reflective.
7. **Payment.** Freemium with a useful free core, or a one-time purchase. The author praises the one-time purchase.

## Relevance to Pact

| Finding | Use in Pact | Limit in Pact |
| --- | --- | --- |
| 1 | The system authorization prompt is the friction of an approval | [ARCHITECTURE.md §16.7](../ARCHITECTURE.md#167-accessibility-and-error-prevention) permits no confirmation step that carries no decision |
| 2 | The review screen shows the terms, the facts, and the permitted decisions only | The facts of [§16.5](../ARCHITECTURE.md#165-clear-results) stay separate |
| 3 | Status color only for status; text labels carry each status | [PLATFORM-STACK.md §3.4](../PLATFORM-STACK.md#34-ui-and-design) selects dynamic color as the base scheme on Android |
| 4 | Not applicable to details | Pact does not publish approval details in notifications, Spotlight, or widgets ([§13.8](../ARCHITECTURE.md#138-screen-and-background)) |
| 5 | Each screen has one task | — |
| 6 | The writing rules of [DESIGN.md §6](../DESIGN.md#6-writing) | The forbidden claims of [§1.3](../ARCHITECTURE.md#13-what-a-successful-verification-means) |
| Opal scores and leaderboards | Not used | A leaderboard needs a server ([§1.4](../ARCHITECTURE.md#14-autonomy-no-backend-of-its-own)); Pact has no analytics |
