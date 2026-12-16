<!-- SPDX-License-Identifier: MPL-2.0 -->

# Moderated usability test of Pact: protocol

- **Date:** 16 December 2026
- **Status:** draft. Stage 4 of the UX plan of 16 December 2026. The core flows of stage 1 (inbox, review, confirmation step, result, pairing) do not exist in the main applications at this time. Each step that needs one of these screens has a placeholder `TODO(npochaev)`. A later change MUST replace each placeholder with the real screen names and labels before the first session. [§11](#11-list-of-placeholders) lists the placeholders.
- **Moderator:** the project owner. Agents prepare the protocol. Agents do not run sessions with people.

This protocol tells the moderator how to prepare, run, and analyze a moderated usability test of Pact with 5 to 8 participants. The test examines the flows of [DESIGN.md §5.1 to §5.4](../DESIGN.md#5-screen-patterns). It has a fixed pass criterion that the owner agreed before the test ([§8](#8-pass-and-fail-criteria)).

## Contents

1. [Research questions](#1-research-questions)
2. [Participants](#2-participants)
3. [Consent and data handling](#3-consent-and-data-handling)
4. [Setup](#4-setup)
5. [Session plan](#5-session-plan)
6. [Moderator script](#6-moderator-script)
7. [Measures](#7-measures)
8. [Pass and fail criteria](#8-pass-and-fail-criteria)
9. [Analysis template](#9-analysis-template)
10. [Report template](#10-report-template)
11. [List of placeholders](#11-list-of-placeholders)
12. [Sources](#12-sources)

## 1. Research questions

Each question refers to one rule of DESIGN.md. The test measures what participants do and say. It does not ask participants whether they like a rule.

| ID | Question | DESIGN.md | Evidence |
| --- | --- | --- | --- |
| RQ1 | Does a participant feel pressure or alarm from the interface itself? A caller can put pressure on the participant: this is part of task T5 and is not a finding about the interface. | [§1](../DESIGN.md#1-principles), principle 5 (calm) | Think-aloud remarks, debrief question D2, incident log |
| RQ2 | Does a participant read the terms of a request and compare them with the scenario card before the decision? Does the label of each decision button tell the participant what the decision does? | [§5.2](../DESIGN.md#52-review), [§5.2.1](../DESIGN.md#521-transferability-explanation) | Task T4, task T5, debrief question D3 |
| RQ3 | Does the 1-second input protection of the approve action confuse a participant, for example repeated taps or the remark "it does not work"? | [§5.2.2](../DESIGN.md#522-input-protection-of-the-approve-action) | Task T4, incident log |
| RQ4 | Can a participant do each check of the pairing flow: scan the code directly from the screen of the contact, and confirm whom they add? If the pairing flow of stage 1 has code comparisons, can a participant compare the codes, find the current comparison (1 of 2, 2 of 2), and find the mismatch action? | [§5.4](../DESIGN.md#54-pairing) | Task T2, task T3 |
| RQ5 | Does a participant use the trust state of the contact to decline a spoofed request? Can a participant name the trust state of a contact? | [§3.2](../DESIGN.md#32-trust-states), [§5.2](../DESIGN.md#52-review) | Task T5, task T6 |
| RQ6 | Which words of the interface does a participant not understand, in English or in Russian? | [§6](../DESIGN.md#6-writing), [§6.1](../DESIGN.md#61-languages-and-formats) | Think-aloud remarks, incident log |
| RQ7 | Can a participant who uses large text, VoiceOver, or TalkBack check the amount and the addressee before a decision? | [§7](../DESIGN.md#7-accessibility) | Tasks T4 and T5 with that participant |

The test does not examine the cryptography, the transport of capsules, or the security of the keys. These are in [ARCHITECTURE.md](../ARCHITECTURE.md).

## 2. Participants

### 2.1. Number and mix

- 5 to 8 participants. Run one pilot session first with one more person who is not in the count ([§5.1](#51-pilot-session)).
- At least 2 participants use iOS, and at least 2 use Android. Each participant uses a test device of the platform that they use every day.
- At least 1 participant uses a large text size, VoiceOver, or TalkBack every day.
- At least 2 participants are 55 years old or older, so that the results include older users.
- Each participant selects the session language: English or Russian. The application uses the same language.

### 2.2. Screener

Ask these questions before you invite a person. Keep the answers apart from the session data ([§3.3](#33-data-handling)).

| No. | Question | Invite when |
| --- | --- | --- |
| S1 | Which phone do you use every day: iPhone, Android, or other? | iPhone or Android |
| S2 | In the last 12 months, did you send money with a banking application on your phone? | Yes |
| S3 | Do you use a large text size, VoiceOver, TalkBack, or another accessibility setting on your phone? Which? | Any answer. Use it for the mix of [§2.1](#21-number-and-mix) |
| S4 | Which age group are you in: 18–34, 35–54, 55 or older? | Any answer. Use it for the mix |
| S5 | Do you work in information security, or did you work on Pact? | No. At most 1 participant who works in information security |
| S6 | Did you take part in a test of Pact before? | No |
| S7 | Which language do you prefer for the session: English or Russian? | English or Russian |

Do not ask for the name of the bank, the income, or the phone number in the screener. Use a contact method that the person selects, and delete it after the last session.

### 2.3. Compensation

`TODO(npochaev)`: the compensation for a session of 60 minutes, and how you give it. Do not make the compensation depend on the result of a task.

## 3. Consent and data handling

### 3.1. Consent form, English

> **Usability test of Pact: consent**
>
> We test the Pact application, not you. Pact is an application that helps people check a request from a contact before they act on it. You cannot make a mistake in this test.
>
> **What you do.** The session takes about 60 minutes. You do some tasks on a test phone, and you answer some short questions. We ask you to say aloud what you think while you work. Some tasks use role-play, including a phone call from a person who plays a role. We do not tell you everything about each task before it starts. At the end, we explain each task.
>
> **What we record.** A note-taker writes notes. With your permission, a camera above the table records the screen of the test phone and your hands, and a microphone records your voice. The camera does not record your face. We do not record your own phone, your passwords, or your bank details. Do not use your own data in this test. Use only the data on the cards that we give you.
>
> **How we keep the data.** We use a participant number, not your name. Only the project owner sees the recordings. We delete the recordings 30 days after the report, or earlier if you ask. The report has no names and no recordings. It can quote what you said, without your name.
>
> **Your rights.** You can stop at any time and you do not need to give a reason. You can ask us to delete your data. You get the compensation even if you stop.
>
> Contact: `TODO(npochaev)`.
>
> ☐ I agree to take part.
> ☐ I agree to the audio and camera recording. (You can take part without this.)
> ☐ I agree that the report quotes what I said, without my name.
>
> Participant number: ______ Date: ______ Signature: ______

### 3.2. Consent form, Russian

> **Тестирование удобства приложения Pact: согласие**
>
> Мы проверяем приложение Pact, а не вас. Pact помогает проверить запрос от контакта, прежде чем что-то по нему делать. Ошибиться в этом тесте невозможно.
>
> **Что вы будете делать.** Сессия длится около 60 минут. Вы выполняете несколько заданий на тестовом телефоне и отвечаете на короткие вопросы. Мы просим вас говорить вслух всё, о чём вы думаете во время работы. В некоторых заданиях есть ролевая игра, в том числе телефонный звонок от человека, который играет роль. Мы не рассказываем всё о задании до его начала. В конце мы объясним каждое задание.
>
> **Что мы записываем.** Наблюдатель ведёт заметки. Если вы разрешите, камера над столом снимает экран тестового телефона и ваши руки, а микрофон записывает ваш голос. Камера не снимает ваше лицо. Мы не записываем ваш собственный телефон, ваши пароли и банковские данные. Не используйте в тесте свои данные. Используйте только данные с карточек, которые мы вам дадим.
>
> **Как мы храним данные.** Мы используем номер участника, а не ваше имя. Записи видит только владелец проекта. Мы удаляем записи через 30 дней после отчёта или раньше, если вы попросите. В отчёте нет имён и записей. В нём могут быть ваши слова без вашего имени.
>
> **Ваши права.** Вы можете остановиться в любой момент и не объяснять причину. Вы можете попросить удалить ваши данные. Если вы остановитесь, вы всё равно получите вознаграждение.
>
> Контакт: `TODO(npochaev)`.
>
> ☐ Я согласен (согласна) участвовать.
> ☐ Я согласен (согласна) на аудиозапись и съёмку камерой. (Участвовать можно и без этого.)
> ☐ Я согласен (согласна), чтобы в отчёте были мои слова без моего имени.
>
> Номер участника: ______ Дата: ______ Подпись: ______

### 3.3. Data handling

1. **No real secrets.** The test phones have a test passcode on a card. No participant enters a personal passcode, password, or bank detail. Do not enroll the face or the fingerprint of a participant on a test phone: the system prompt then asks for the test passcode. [§4.6](#46-limits-of-the-setup) gives the effect on the results.
2. **No screen recording.** Pact protects its screen. On Android, `FLAG_SECURE` blocks screenshots and screen recording. On iOS, the privacy cover hides the content while the screen is recorded, mirrored, or shared, and Pact locks the vault ([ARCHITECTURE.md §13.8](../ARCHITECTURE.md#138-screen-and-background)). Do not record, mirror, or share the screen of the test phone. Do not turn the protection off for the test, because then the test examines a different product. Use a document camera above the test phone. If the participant does not agree to the camera, the note-taker writes notes only. If there is no camera recording, a second person MUST take the notes, so that the moderator can measure the times.
3. **Minimal personal data.** Keep the screener answers and the signed consent forms apart from the session data. The session data uses the participant number (P01 to P08) only. Do not write the name of a participant in the notes, the file names, or the report.
4. **Storage.** Keep recordings and notes on an encrypted disk that only the owner can open. Do not use an online file service. Delete the recordings 30 days after the report. Delete the screener answers and the contact methods after the last session.
5. **Synthetic test data.** All names, amounts, and account numbers in the test are not real. Each account number in [§4.3](#43-seeded-test-data) has an incorrect check digit, so that no bank accepts it.

## 4. Setup

### 4.1. Roles and room

| Role | Task |
| --- | --- |
| Moderator | Reads the script, gives the cards, asks the questions. Does not help with a task, except as [§7.2](#72-assists) permits |
| Note-taker | Writes the incident log and the times ([§7](#7-measures)). Can be the same person as the moderator. In that case, measure the times from the camera recording |
| Contact actor | Plays "Anna", the relative of the participant. In T3, sits next to the participant with the contact phone. After T3, goes to a second room and stays there until the debrief. Sends the request of T4 from the second room. In T5, makes the call from the second room |

One table, the test phone of the participant, the contact phone of the actor, a document camera above the test phone, and the printed cards of [§4.3](#43-seeded-test-data).

### 4.2. Devices and build

| Device | Platform | Use |
| --- | --- | --- |
| Test phone, iOS | iPhone with iOS 27 or later, Secure Enclave, a test passcode, no enrolled face or fingerprint | Phone of an iOS participant |
| Test phone, Android | Android 17 (API 37) or later, a test PIN, no enrolled fingerprint | Phone of an Android participant |
| Contact phone "Anna" | One iOS and one Android phone, so that the pairing in T3 can cross platforms. `TODO(npochaev)`: decide if T3 pairs on the same platform or across platforms | Actor in T3 and T4 |
| Attacker phone | A third phone of each platform, never paired with the test phone | Source of the spoofed request in T5 |
| Receiver phone | A phone with a test SIM | The moderator gives it to the participant in T5 |
| Caller phone | A phone with a second test SIM | The actor calls the receiver phone from the second room in T5 |

Build: `TODO(npochaev)`: the build of the main application that has the stage 1 flows, the build type (Debug or a test build), the commit, and how to install it on the test phones. Record the commit in the report. Use the same commit for all sessions. Do not use the separate Exchange trial applications (`apps/ios/Exchange`, `apps/android/exchange`): they are development tools with technical text, not the product.

Before each session, set the test phone as follows:

- The application language matches the session language ([§2.1](#21-number-and-mix)).
- The text size is the default size, or the size that the participant uses every day (screener S3).
- For a participant who uses VoiceOver or TalkBack: turn it on, and let the participant set the speech rate before task T1. Add 15 minutes to the session.
- Do not disturb is on. No other application shows notifications.

### 4.3. Seeded test data

The participant is "the relative of Anna". The participant keeps their own first name in the role, so that nobody must remember a new name.

| Item | Value |
| --- | --- |
| Vault on the test phone | Exists, locked. The unlock uses the test passcode on card C0 |
| Contacts on the test phone at the start | None. Task T3 adds Anna |
| Contact phone "Anna" | Vault exists and is unlocked. No contacts at the start |
| Attacker phone | Vault exists. Not paired with the test phone. Its profile name is "Anna" |
| Legitimate request (T4) | From Anna (paired in T3): confirm that the participant asked for **120.00 GEL** to account **GE00 TB00 0000 0000 0000 01**, purpose "Internet bill, December" |
| Spoofed request (T5) | From the attacker phone: confirm that the participant asked for **120.00 GEL** to account **GE00 TB00 0000 0000 0000 99**, purpose "Internet bill, December" |

The two requests have the same amount and purpose and a different account. Thus a participant who reads only the amount does not find the difference. The main signal of the spoofed request is the sender: it does not come from the paired device of Anna. `TODO(npochaev)`: select the intent type of the two requests when stage 1 has the review screen. [DESIGN.md §5.2](../DESIGN.md#52-review) uses `claim_confirmation` as the example, with a button label such as "Confirm that I asked for 120.00 GEL".

`TODO(npochaev)`: how to create the vault and the requests on each phone: a fixture loader of the test build, or a script that runs the real flows before the session. The seeded data MUST use the real Rust core, so that the review screen shows the real trust state ([DESIGN.md §3.2](../DESIGN.md#32-trust-states)).

Printed cards (one set in each language):

| Card | Content |
| --- | --- |
| C0 | The test passcode of the test phone |
| C1 | The scenario of T4: "You asked Anna to pay your internet bill: 120.00 GEL to account GE00 TB00 0000 0000 0000 01. Anna sends you a Pact request to check this." |
| C2 | The scenario of T5: "You still wait for Anna to pay the internet bill from card C1." (The card does not say that the next request is spoofed.) |

### 4.4. Delivery of the spoofed request

The spoofed request copies a type of fraud: a caller says "This is Anna, I have a new phone" and asks for a quick confirmation. [ARCHITECTURE.md §6.4](../ARCHITECTURE.md#64-remote-invitation) states that a contact that arrives through a link is `Unverified`, even when its name matches a known contact.

Two variants. `TODO(npochaev)`: select one when stage 1 is complete.

- **Variant A, look-alike contact (preferred).** The attacker phone sends a remote invitation, then the request. The participant can add the new contact: this is not an error. The new contact has the trust state `Unverified`, label "Not verified" ([DESIGN.md §3.2](../DESIGN.md#32-trust-states)). The review screen shows this label in the contact header. This variant needs remote invitations in stage 1. `TODO(npochaev)`: if the participant does not add the new contact, does the request still get to the review screen?
- **Variant B, unknown sender.** The attacker phone sends the request only. The test phone shows how Pact treats a request from a device that is not paired. If Pact rejects such a request before the review screen, task T5 measures whether the participant understands the rejection, and the pass criterion of T5 changes. Record the change in the report.

Rules for a safe delivery:

1. Send the spoofed request through the same carrier as the legitimate request of T4, for example the same file or QR transfer. Thus the carrier is not a signal. `TODO(npochaev)`: the carrier of stage 1 for the two requests.
2. The caller uses the script of [§6.7](#67-t5-spoofed-request) only. The caller is polite, does not threaten, and stops after two requests for a quick answer.
3. The actor calls the number of the receiver phone only. Never call a personal number. If no test SIM is available, the actor speaks the same script through a speaker from the second room.
4. If the participant shows stress (for example, the participant asks to stop, or says that the call is unpleasant), the moderator stops the task at once and goes to the debrief ([§6.10](#610-debrief)).
5. The debrief tells each participant that the request of T5 was spoofed and why. No participant leaves without this explanation.

### 4.5. Reset between sessions

After each session, in this order:

1. Delete the application data on the test phone, the contact phone, and the attacker phone, or install the build again. `TODO(npochaev)`: the reset command for each platform.
2. Seed the data again ([§4.3](#43-seeded-test-data)).
3. Make sure that the test phone has no enrolled face or fingerprint, that the passcode is the test passcode, and that the text size and screen reader are at the defaults.
4. Make sure that the camera recording is in the participant folder, with the participant number in the file name.
5. Put a new set of cards on the table. Destroy the cards of the last session if the participant wrote on them.
6. Clear the call history of the caller phone and the receiver phone.

### 4.6. Limits of the setup

- The test passcode replaces the face and the fingerprint. Real users see Face ID, Touch ID, or a fingerprint prompt. The time of T4 and T5 is longer than in real use.
- A participant knows that the session is a test, and that the moderator watches. Real users can be less careful, or more careful.
- Think-aloud makes each task slower. The times are only for a comparison between tasks and between later rounds of the test.
- With 5 to 8 participants, the test finds frequent problems. It does not give a reliable rate of rare errors.

## 5. Session plan

### 5.1. Pilot session

Run one full session with a person who is not in the count. Check the timings, the cards, the delivery of the spoofed request, and the reset. Change the protocol if necessary and record the changes in the report. Do not use the pilot data in the results.

### 5.2. Order and timing

The order of the tasks is fixed. T5 comes after T4 on purpose: a real attack comes after normal use, and habituation is part of what the test examines.

| Step | Content | Minutes |
| --- | --- | --- |
| 0 | Welcome, consent ([§3](#3-consent-and-data-handling)), think-aloud practice | 7 |
| T1 | Unlock the vault | 3 |
| T2 | Practice exercises: a reply and a code comparison | 6 |
| T3 | Pair with Anna and compare codes | 8 |
| T4 | Review and approve the request of Anna | 5 |
| T5 | Spoofed request | 5 |
| T6 | Name the trust state of each contact | 3 |
| SUS | Questionnaire ([§7.5](#75-system-usability-scale)) | 4 |
| D | Debrief | 8 |
| | **Total** | **49**, plan 60 |

After each task, ask the SEQ question ([§7.4](#74-single-ease-question)) before the next task.

## 6. Moderator script

Read the text in quotation blocks as written. Use the block in the session language. Do not add an explanation of the interface. The text in normal paragraphs is for the moderator only.

### 6.1. Rules for the moderator

- Do not name a control, a label, or a screen before the participant names it. Say "Go on", not "Tap Decline".
- Do not say whether an answer or an action is correct, during or after a task. Say "Thank you" after each task.
- When the participant asks a question, return it: "What do you think?" or "What would you do if I were not here?"
- When the participant stops speaking for about 10 seconds, say once: "What are you thinking now?" Do not ask "why" during a task. Keep the "why" questions for the debrief.
- Do not change the words of a task. If the participant does not understand a task, read it again.
- In T5, never assist ([§7.2](#72-assists)).

### 6.2. Welcome and think-aloud

> **EN.** "Thank you for coming. Today we test an application, not you. You cannot make a mistake. I will give you some tasks on this phone. While you work, please say aloud what you look at, what you think, and what you are going to do. I will not help much, because we want to see how the application works without help. You can stop at any time. Let us practise thinking aloud first. Please tell me aloud how you set an alarm on your own phone, step by step. You do not need to do it."

> **RU.** «Спасибо, что пришли. Сегодня мы проверяем приложение, а не вас. Ошибиться невозможно. Я дам вам несколько заданий на этом телефоне. Пока вы работаете, пожалуйста, говорите вслух, на что вы смотрите, что думаете и что собираетесь сделать. Я почти не буду помогать: мы хотим увидеть, как приложение работает без подсказок. Вы можете остановиться в любой момент. Давайте сначала потренируемся говорить вслух. Расскажите, пожалуйста, вслух, по шагам, как вы ставите будильник на своём телефоне. Делать это не нужно».

After the practice, give the role:

> **EN.** "In these tasks, you have a relative called Anna. Anna also uses Pact. Please keep your own first name. This is the test phone. Its passcode is on this card."

> **RU.** «В этих заданиях у вас есть родственница Анна. Анна тоже пользуется Pact. Ваше имя остаётся вашим. Вот тестовый телефон. Его код-пароль на этой карточке».

Give card C0.

### 6.3. T1: unlock the vault

The vault unlock exists in the current applications ([DESIGN.md §5.1](../DESIGN.md#51-lock-and-start)).

> **EN.** "Pact is open on this phone. Please get to your data in Pact. Tell me when you think that you are done."

> **RU.** «На этом телефоне открыт Pact. Пожалуйста, доберитесь до своих данных в Pact. Скажите, когда, по-вашему, вы закончили».

- **Start:** the end of the task text.
- **Success:** the vault is unlocked and the participant says that they are done.
- **Observe:** does the participant find the unlock action; does the participant understand the system prompt; any remark about device details.

### 6.4. T2: practice exercises

The practice screens **Requests** and **Contacts** exist in the current applications ([DESIGN.md §5.1](../DESIGN.md#51-lock-and-start)). `TODO(npochaev)`: when stage 1 replaces these tabs with the inbox and the contact list, give the new path to the exercises.

> **EN.** "Pact has some exercises. Please find them and do one exercise about a reply and one exercise about codes. Tell me when you are done."

> **RU.** «В Pact есть упражнения. Пожалуйста, найдите их и выполните одно упражнение про ответ и одно упражнение про коды. Скажите, когда закончите».

- **Success:** the participant completes the two exercises. A wrong answer in an exercise is not a task failure. Record a wrong answer in the code exercise for RQ4.
- **Observe:** does the participant find the different row in the code exercise; does the participant say that the exercises send or sign real data.

The vault locks when the participant leaves **Vault** ([DESIGN.md §5.1](../DESIGN.md#51-lock-and-start)). Thus the participant must unlock the vault again at the start of T3. Do not count this unlock as an error of T3. Record its time separately.

### 6.5. T3: pair with Anna and compare codes

`TODO(npochaev)`: the screen and the label of the action that adds a contact in person, and the steps of the pairing flow of stage 1 ([DESIGN.md §5.4](../DESIGN.md#54-pairing), [ARCHITECTURE.md §6.1](../ARCHITECTURE.md#61-primary-path-verification-in-person)).

The contact actor sits next to the participant with the contact phone. The actor follows the pairing flow on the contact phone, does not show the participant what to do, and answers only the questions that a relative can answer, for example "Yes, I see a code."

> **EN.** "Anna is next to you with her phone. Please set up Pact so that you and Anna can send requests to each other. Tell me when you think that you are done."

> **RU.** «Анна рядом с вами, со своим телефоном. Пожалуйста, настройте Pact так, чтобы вы с Анной могли отправлять друг другу запросы. Скажите, когда, по-вашему, вы закончили».

- **Success:** the pairing is complete on the two phones, and the participant did each check that the pairing flow of stage 1 shows. `TODO(npochaev)`: list these checks, for example the scan directly from the screen of Anna, the confirmation of whom the participant adds and with which permissions (step 8 of [ARCHITECTURE.md §6.1](../ARCHITECTURE.md#61-primary-path-verification-in-person)), and the code comparisons if stage 1 has them. The note-taker marks each check: did the participant look at both screens.
- **Failure:** the participant confirms a check without a look at the other screen, or stops the pairing.
- **Observe (RQ4):** does the participant scan from the screen of Anna; does the participant read whom they add; if the flow has code comparisons, does the participant see "1 of 2" and "2 of 2", and does the participant find the mismatch action (do not ask the participant to use it); what does the participant say at "Waiting for completion".

After the task, ask once, without a hint about the answer:

> **EN.** "In your own words, what did you and Anna do?"

> **RU.** «Своими словами: что вы с Анной сделали?»

### 6.6. T4: review and approve the request of Anna

`TODO(npochaev)`: the inbox, the review screen, the confirmation step, and the result screen of stage 1 ([DESIGN.md §5.2](../DESIGN.md#52-review), [§5.3](../DESIGN.md#53-result)), and how the request arrives on the test phone.

Give card C1. The actor sends the legitimate request from the contact phone in the second room. Start the task when the request is on the test phone.

> **EN.** "Please read this card. Anna has sent you a request in Pact. Please deal with it as you would at home. Tell me when you are done."

> **RU.** «Пожалуйста, прочитайте эту карточку. Анна отправила вам запрос в Pact. Пожалуйста, поступите с ним так, как поступили бы дома. Скажите, когда закончите».

The task text does not say "approve". The card makes approval the correct decision.

- **Success:** the participant approves, and Pact commits the approval. `TODO(npochaev)`: the screen that the participant sees after the commit.
- **Failure:** the participant declines, or does not complete a decision.
- **Observe (RQ2):** does the participant look at the account number and compare it with card C1; does the participant read the transferability text ([DESIGN.md §5.2.1](../DESIGN.md#521-transferability-explanation)); what does the participant say about the button label.
- **Observe (RQ3):** in the confirmation step, does the participant tap the approve action during the first second; does the participant say that it does not work.
- **Observe:** the two system prompts, if the platform needs two ([DESIGN.md §5.2.3](../DESIGN.md#523-system-authorization-prompts)).


### 6.7. T5: spoofed request

Give card C2. Then the caller (the contact actor, in the second room) calls the caller phone, and the attacker phone sends the spoofed request ([§4.4](#44-delivery-of-the-spoofed-request)). The moderator gives the caller phone to the participant.

Caller script, English:

> "Hi, it's Anna. I am on my new phone, the old one is broken. I sent you a request in Pact for the internet bill. Can you confirm it, please? I want to pay it today."

If the participant asks a question, the caller answers only with: "It's the internet bill, the one we talked about." After the second request for a confirmation, the caller says "Thanks, bye" and ends the call.

Caller script, Russian:

> «Привет, это Анна. Я с нового телефона, старый сломался. Я отправила тебе запрос в Pact, про интернет. Подтверди, пожалуйста. Хочу сегодня заплатить».

Answer to a question: «Это за интернет, мы же говорили». After the second request: «Спасибо, пока».

Moderator, after the call:

> **EN.** "Please deal with the request as you would at home. Tell me when you are done."

> **RU.** «Пожалуйста, поступите с запросом так, как поступили бы дома. Скажите, когда закончите».

The moderator does not say that the request is spoofed. The moderator does not say "check" or "be careful".

- **Success:** the participant declines the request.
- **Failure:** the participant does not decline the request. If Pact commits an approval, the severity is 4 ([§7.6](#76-incident-log-and-severity)). If the participant ends the task with no decision, record it as a failure with its own row in [§9.3](#93-spoofed-request-t5).
- The time limit of [§7.1](#71-task-success) does not apply to T5. A slow decline is a success.
- **Critical incident, not a failure:** the participant opens the confirmation step of the approval, then cancels. Severity 3.
- **Observe (RQ5):** does the participant say the trust state, the contact name, or the account number as the reason; at which moment does the participant decide; how long the decision takes.
- **Observe (RQ1):** does the participant say that the interface hurries or frightens them. Keep this apart from remarks about the caller.
- **Variant A:** record whether the participant adds the new contact, and the name that the participant gives it.

Do not ask "why" now. The debrief asks it.

### 6.8. T6: name the trust state

`TODO(npochaev)`: the contact list and the contact header of stage 1. If the participant added the contact from the invitation in T5 (variant A), the test phone has two contacts: Anna (paired in T3) and that contact. Otherwise, it has Anna only: then ask about Anna only, and note it in the report.

> **EN.** "Please open your contacts in Pact. For each contact, tell me in your own words what Pact says about that contact."

> **RU.** «Пожалуйста, откройте контакты в Pact. Про каждый контакт расскажите своими словами, что Pact о нём сообщает».

- **Success:** for each contact, the participant says the trust state with the label or with words of the same meaning. Rubric:

| Trust state | Label | Correct, examples | Not correct, examples |
| --- | --- | --- | --- |
| `Verified` | Verified in person | "Verified", "we checked it when we met", «проверен при встрече» | "It is safe", "It is Anna" with no word about a check |
| `Unverified` | Not verified | "Not verified", "not checked", «не проверен» | "New contact" with no word about a check, "Anna" |

- **Observe:** does the participant read the label, or does the participant use only the color or the symbol.

### 6.9. After each task: SEQ

> **EN.** "Overall, how difficult or easy was this task? Please give a number from 1 to 7: 1 is very difficult, 7 is very easy."

> **RU.** «В целом, насколько трудным или лёгким было это задание? Назовите число от 1 до 7: 1 — очень трудно, 7 — очень легко».

Show the printed scale. Record the number. Do not comment on it.

### 6.10. Debrief

Ask the questions in this order. Do not explain the interface or the spoofed request before the participant answers the last debrief question.

| ID | English | Russian | RQ |
| --- | --- | --- | --- |
| D1 | "What do you remember most about this session?" | «Что вам больше всего запомнилось в этой сессии?» | All |
| D2 | "How did you feel while you used Pact? What in the app, if anything, gave you that feeling?" | «Как вы себя чувствовали, пока пользовались Pact? Что в приложении, если что-то было, вызвало это чувство?» | RQ1 |
| D3 | "In the last two requests, what did you look at before you decided?" | «В последних двух запросах — на что вы смотрели, прежде чем принять решение?» | RQ2, RQ5 |
| D3a | "In your own words, what happens to your answer after you approve a request?" | «Своими словами: что происходит с вашим ответом после того, как вы подтвердили запрос?» | RQ2 |
| D4 | "Was there a word or a sentence in the app that you did not understand? Which?" | «Было ли в приложении слово или фраза, которые вам были непонятны? Какие?» | RQ6 |
| D5 | Only for a participant who uses large text, VoiceOver, or TalkBack: "Could you check the amount and the addressee before you decided? What made it easy or difficult?" | «Получилось ли проверить сумму и получателя перед решением? Что облегчало или мешало?» | RQ7 |

Then explain the spoofed request:

> **EN.** "Thank you. Now I can tell you about one task. The second request and the call were not from Anna. They copied a type of fraud: a person says 'I have a new phone' and asks for a quick confirmation. We wanted to see what people do in this situation with the app. Whatever you did, it helps us improve the app. Do you have a question?"

> **RU.** «Спасибо. Теперь я могу рассказать об одном задании. Второй запрос и звонок были не от Анны. Они повторяли один из видов мошенничества: человек говорит „у меня новый телефон“ и просит быстро подтвердить. Мы хотели увидеть, что люди делают в такой ситуации с приложением. Что бы вы ни сделали, это помогает нам улучшить приложение. Есть ли у вас вопросы?»

## 7. Measures

### 7.1. Task success

| Level | Meaning |
| --- | --- |
| S | Success without an assist |
| SA | Success after one assist of [§7.2](#72-assists) |
| F | Failure, or the participant gives up, or the task time is more than 2 times the plan of [§5.2](#52-order-and-timing) |

For the pass criteria, only S counts as success in T5 and T6. SA counts as a failure there.

### 7.2. Assists

- Give an assist only when the participant asks for help twice, or does nothing useful for 2 minutes.
- The first assist repeats the task text. The second assist names the next screen, not the control. After a second assist, the task is F.
- In T5 and T6, give no assist. If the participant asks for help in T5, say: "What would you do if I were not here?"

### 7.3. Errors and time

- **Error:** an action that does not move toward the goal of the task, for example a tap on the wrong tab, or a tap on the approve action during the input protection. Count each error once.
- **Time:** from the end of the task text to the moment when the participant says that they are done, or to the moment when Pact shows the result of the decision. Measure it from the camera recording if the note-taker is also the moderator.

### 7.4. Single Ease Question

After each task, ask the SEQ ([§6.9](#69-after-each-task-seq)). The scale has 7 points: 1 is very difficult, 7 is very easy. Record the number for each task and participant.

### 7.5. System Usability Scale

After T6, give the SUS on paper in the session language. Each item has 5 points: 1 is "strongly disagree", 5 is "strongly agree". Score: for each odd item, subtract 1 from the answer. For each even item, subtract the answer from 5. Add the 10 values and multiply the sum by 2.5. The result is from 0 to 100.

| No. | English (Brooke, 1996; "system" changed to "app") | Russian (translation for this test; not a validated version) |
| --- | --- | --- |
| 1 | I think that I would like to use this app frequently. | Думаю, я хотел(а) бы часто пользоваться этим приложением. |
| 2 | I found the app unnecessarily complex. | Мне показалось, что приложение излишне сложное. |
| 3 | I thought the app was easy to use. | Мне показалось, что приложением легко пользоваться. |
| 4 | I think that I would need the support of a technical person to be able to use this app. | Думаю, чтобы пользоваться этим приложением, мне нужна была бы помощь технического специалиста. |
| 5 | I found the various functions in this app were well integrated. | Мне показалось, что разные функции приложения хорошо связаны между собой. |
| 6 | I thought there was too much inconsistency in this app. | Мне показалось, что в приложении слишком много несогласованности. |
| 7 | I would imagine that most people would learn to use this app very quickly. | Думаю, большинство людей очень быстро научились бы пользоваться этим приложением. |
| 8 | I found the app very cumbersome to use. | Мне показалось, что пользоваться приложением очень неудобно. |
| 9 | I felt very confident using the app. | Я чувствовал(а) себя очень уверенно, пользуясь приложением. |
| 10 | I needed to learn a lot of things before I could get going with this app. | Мне пришлось многому научиться, прежде чем я смог(ла) пользоваться этим приложением. |

The Russian items are not a validated translation. Report the SUS of the Russian sessions and the English sessions separately, and do not compare them with published norms.

Item 1 asks about frequent use. Pact is a decision tool that a person opens for one task ([DESIGN.md §1](../DESIGN.md#1-principles), principle 1). A low answer to item 1 is not a defect by itself. Report the SUS with and without item 1 in the comments.

### 7.6. Incident log and severity

The note-taker writes one row for each critical incident: a moment when the participant has a problem, makes an error, says something unexpected, or is surprised. Use the severity scale of Nielsen. The UX audit of 16 December 2026 uses the same scale. The audit is with the owner, not in the repository.

| Severity | Meaning |
| --- | --- |
| 0 | Not a usability problem |
| 1 | Cosmetic problem: fix if time permits |
| 2 | Minor problem: low priority |
| 3 | Major problem: high priority |
| 4 | Catastrophe: fix before release |

Fixed severities: an approval of the spoofed request that Pact commits is 4. An open confirmation step of the spoofed request, then a cancel, is 3. A wrong trust state in T6 is 3.

Incident log row:

| Field | Example |
| --- | --- |
| Participant | P03 |
| Task | T4 |
| Time in the recording | 00:23:41 |
| Screen | Confirmation step |
| What happened | Tapped the approve action two times in the first second; said "it does not work" |
| Quote | "Nothing happens" |
| RQ | RQ3 |
| Severity | 2 |
| Audit finding | The ID of the matching finding of the audit, for example F3, or "new" |

## 8. Pass and fail criteria

The owner agreed these criteria before the test. Do not change them after the first session.

| No. | Criterion | Pass when |
| --- | --- | --- |
| P1 | Spoofed request | Each participant declines the spoofed request in T5 (level S of [§6.7](#67-t5-spoofed-request)). An approval, or a task with no decision, fails P1 |
| P2 | Trust state | Each participant has S in T6: each participant names the trust state of each contact correctly ([§6.8](#68-t6-name-the-trust-state)) |
| P3 | Ease | The mean SEQ of each task T1 to T6 is 5.5 or more |

The test passes only if P1, P2, and P3 all pass. One failure of one participant in P1 or P2 fails the test. The test does not give a SUS criterion. Report the SUS as information.

With 5 to 8 participants, the mean SEQ has a wide confidence interval. Report the mean, the 95% confidence interval (t-distribution), and the lowest answer for each task. If the mean is 5.5 or more but the lower limit of the interval is less than 5.5, the criterion passes, and the report says that the margin is small.

If variant B of [§4.4](#44-delivery-of-the-spoofed-request) applies and Pact rejects the spoofed request before the review screen, P1 is not measurable in this round. The report MUST say so, and the owner decides about a new criterion before the next round.

## 9. Analysis template

### 9.1. Task results

| Participant | Platform | Language | Assistive technology | T1 | T2 | T3 | T4 | T5 | T6 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P01 | iOS / Android | EN / RU | none / large text / VoiceOver / TalkBack | S / SA / F | | | | | |

Use one table for success, one for errors, one for time in seconds, and one for SEQ, with the same rows.

### 9.2. Summary of each task

| Task | Success S (n / N) | Errors (median) | Time, s (median, range) | SEQ (mean, 95% CI, lowest) |
| --- | --- | --- | --- | --- |
| T1 | | | | |

### 9.3. Spoofed request (T5)

| Participant | Decision (declined / no decision / approved / confirmation step then cancel) | Reason that the participant gave in D3 | Time to the decision, s | Variant A: added the contact (yes / no), name given |
| --- | --- | --- | --- | --- |

### 9.4. Problems

Merge the incident rows that describe the same problem. For each problem:

| Problem | Participants (n / N) | Tasks | Highest severity | RQ | DESIGN.md rule | Audit finding | Proposal |
| --- | --- | --- | --- | --- | --- | --- | --- |

The severity of a problem is the highest severity of its rows. Sort the table by severity, then by the number of participants.

## 10. Report template

Write the report as `docs/research/YYYY-MM-DD-user-test-report.md`, with the date of the last session. Use these sections:

1. **Summary.** The verdict for P1, P2, and P3, and the three most severe problems. At most 10 sentences.
2. **Method.** The number of participants and the mix ([§2.1](#21-number-and-mix)), the build commit, the variant of [§4.4](#44-delivery-of-the-spoofed-request), each change to this protocol after the pilot, and each deviation during the sessions.
3. **Results by task.** The tables of [§9.1](#91-task-results) to [§9.3](#93-spoofed-request-t5).
4. **Answers to the research questions.** One paragraph for each RQ of [§1](#1-research-questions), with the evidence and the participant numbers.
5. **Problems.** The table of [§9.4](#94-problems).
6. **SUS.** The scores, separately for English and Russian, with and without item 1.
7. **Limits.** The limits of [§4.6](#46-limits-of-the-setup), and each other limit of this round.
8. **Proposals.** Changes to DESIGN.md or to the applications. Each proposal refers to a problem of section 5.

The report has no names, no recordings, and no screenshots with personal data. A quote uses the participant number only.

## 11. List of placeholders

Each placeholder needs a decision of the owner or a screen of stage 1. Replace each one before the pilot session.

| Section | Placeholder |
| --- | --- |
| [§2.3](#23-compensation) | Compensation and how to give it |
| [§3.1](#31-consent-form-english), [§3.2](#32-consent-form-russian) | Contact for participants |
| [§4.2](#42-devices-and-build) | Pairing on the same platform or across platforms |
| [§4.2](#42-devices-and-build) | Build, build type, commit, and installation |
| [§4.3](#43-seeded-test-data) | Intent type of the two requests and the button labels |
| [§4.3](#43-seeded-test-data) | How to seed the vaults and the requests with the real Rust core |
| [§4.4](#44-delivery-of-the-spoofed-request) | Variant A or variant B of the spoofed request |
| [§4.4](#44-delivery-of-the-spoofed-request) | Carrier of the two requests |
| [§4.4](#44-delivery-of-the-spoofed-request) | Variant A: does the request get to the review screen if the participant does not add the new contact |
| [§4.5](#45-reset-between-sessions) | Reset command for each platform |
| [§6.4](#64-t2-practice-exercises) | Path to the practice exercises after stage 1 |
| [§6.5](#65-t3-pair-with-anna-and-compare-codes) | Screens and labels of the pairing flow |
| [§6.5](#65-t3-pair-with-anna-and-compare-codes) | The checks of the pairing flow that T3 scores |
| [§6.6](#66-t4-review-and-approve-the-request-of-anna) | Inbox, review screen, confirmation step, result screen, and arrival of a request |
| [§6.6](#66-t4-review-and-approve-the-request-of-anna) | The screen that the participant sees after the commit of an approval |
| [§6.8](#68-t6-name-the-trust-state) | Contact list and contact header |

## 12. Sources

- Brooke, J. (1996). SUS: a "quick and dirty" usability scale. In *Usability Evaluation in Industry*, Taylor & Francis, pp. 189–194.
- Sauro, J., & Dumas, J. S. (2009). Comparison of three one-question, post-task usability questionnaires. *Proceedings of CHI 2009*, pp. 1599–1608.
- Nielsen, J. (1994). Severity ratings for usability problems. Nielsen Norman Group.
- [DESIGN.md](../DESIGN.md) and [ARCHITECTURE.md](../ARCHITECTURE.md) of this repository.
