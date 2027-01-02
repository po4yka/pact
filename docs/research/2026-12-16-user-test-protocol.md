<!-- SPDX-License-Identifier: MPL-2.0 -->

# Moderated usability test of Pact: protocol

- **Date:** 16 December 2026
- **Status:** draft, updated for the [main trial through P4](../IMPLEMENTATION-STATUS.md). This is a plan, with no participant results. The current trial rejects the unrelated T5 file before review. Check the T6 directory labels in each build. These checks affect P1 and P2 in [§8](#8-pass-and-fail-criteria). The scenarios M1 to M3 of [§6.9](#69-m1-to-m3-what-a-result-proves) use printed cards with the drafts of ADR-053 (candidate). No build has `call_check`. Resolve [the pilot decisions](#11-list-of-placeholders) before recruitment.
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
| RQ4 | Can a participant do each check of the pairing flow: scan the code directly from the screen of the contact, and confirm whom they add? Can a participant compare the codes, find the current comparison (1 of 2, 2 of 2), and find the mismatch action? | [§5.4](../DESIGN.md#54-pairing) | Task T2, task T3 |
| RQ5 | Does a participant use the trust state of the contact to decline a spoofed request? Can a participant name the trust state of a contact? | [§3.2](../DESIGN.md#32-trust-states), [§5.2](../DESIGN.md#52-review) | Task T5, task T6 |
| RQ6 | Which words of the interface does a participant not understand, in English or in Russian? | [§6](../DESIGN.md#6-writing), [§6.1](../DESIGN.md#61-languages-and-formats) | Think-aloud remarks, incident log |
| RQ7 | Can a participant who uses large text, VoiceOver, or TalkBack check the amount and the addressee before a decision? | [§7](../DESIGN.md#7-accessibility) | Tasks T4 and T5 with that participant |
| RQ8 | What does a participant think that the result of a call check, of an opinion about a payment, or of a new remote contact during a call proves? | [§6](../DESIGN.md#6-writing) | Scenarios M1 to M3 |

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

`TODO(npochaev)`: the compensation for a session of 70 minutes, and how you give it. Do not make the compensation depend on the result of a task.

## 3. Consent and data handling

### 3.1. Consent form, English

> **Usability test of Pact: consent**
>
> We test the Pact application, not you. Pact is an application that helps people check a request from a contact before they act on it. You cannot make a mistake in this test.
>
> **What you do.** The session takes about 70 minutes. You do some tasks on a test phone, you look at some printed cards, and you answer some short questions. We ask you to say aloud what you think while you work. Some tasks use role-play, including a phone call from a person who plays a role. We do not tell you everything about each task before it starts. At the end, we explain each task.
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
> **Что вы будете делать.** Сессия длится около 70 минут. Вы выполняете несколько заданий на тестовом телефоне, смотрите печатные карточки и отвечаете на короткие вопросы. Мы просим вас говорить вслух всё, о чём вы думаете во время работы. В некоторых заданиях есть ролевая игра, в том числе телефонный звонок от человека, который играет роль. Мы не рассказываем всё о задании до его начала. В конце мы объясним каждое задание.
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
5. **Synthetic test data.** All names, amounts, and account numbers in the test are not real. Use the fictional values in [§4.3](#43-seeded-test-data) only in Pact. Do not submit them to a bank or payment service.

## 4. Setup

### 4.1. Roles and room

| Role | Task |
| --- | --- |
| Moderator | Reads the script, gives the cards, asks the questions. Does not help with a task, except as [§7.2](#72-assists) permits |
| Note-taker | Writes the incident log and the times ([§7](#7-measures)). Can be the same person as the moderator. If the participant declines recording, use a timer and written notes. Otherwise the owner can measure times from the recording |
| Contact actor | Plays "Anna", the relative of the participant. In T3, sits next to the participant with the contact phone. After T3, goes to a second room and stays there until the debrief. Sends the request of T4 from the second room. In T5, makes the call from the second room |

One table, the test phone of the participant, the contact phone of the actor, a document camera above the test phone, and the printed cards of [§4.3](#43-seeded-test-data).

### 4.2. Devices and build

| Device | Platform | Use |
| --- | --- | --- |
| Test phone, iOS | iPhone with iOS 27 or later, Secure Enclave, a test passcode, no enrolled face or fingerprint | Phone of an iOS participant |
| Test phone, Android | Android 17 (API 37) or later, a test PIN, no enrolled fingerprint | Phone of an Android participant |
| Contact phone "Anna" | Have iOS and Android available. Record the selected platform pair before the pilot. | Actor in T3 and T4 |
| Attacker phone | A separate phone, never paired with the participant phone. Pair it with a spare test device for variant B. | Source of the unrelated file in T5 |
| Practice phone | Same platform, language, text size and revision as the participant phone. Use the main Release configuration with the local exercises. | T2 only, if the guide is unavailable after vault setup |
| Receiver phone | A phone with a test SIM | The moderator gives it to the participant in T5 |
| Caller phone | A phone with a second test SIM | The actor calls the receiver phone from the second room in T5 |

Use the main apps for T1 and T3 to T6. Install [Android debug](../../apps/android/README.md) and [iOS Debug with the trial XCFramework](../../apps/ios/README.md). Record the commit, configurations and installation steps before the pilot. Keep them fixed across sessions. Exclude the separate Stage B apps and UI test modes. Check that both trial phones can sign with the test credentials.

Before each session, set the test phone as follows:

- The application language matches the session language ([§2.1](#21-number-and-mix)).
- The text size is the default size, or the size that the participant uses every day (screener S3).
- For a participant who uses VoiceOver or TalkBack: turn it on, and let the participant set the speech rate before task T1. Add 15 minutes to the session.
- Do not disturb is on. No other application shows notifications.

### 4.3. Seeded test data

The participant is "the relative of Anna". Use the role without a real name. Use test device names. Verify the name and device identifier on each phone during setup.

| Item | Value |
| --- | --- |
| Vault on the test phone | Exists, locked. The unlock uses the test passcode on card C0 |
| Contacts on the test phone at the start | None. Task T3 adds Anna |
| Contact phone "Anna" | Vault exists and is unlocked. No contacts at the start |
| Attacker phone | Separate test installation. Use a fictional device name. It has no relationship with the participant phone. |
| Legitimate request (T4) | From Anna (paired in T3): confirm that the participant asked for **120.00 GEL** to account **GE00 TB00 0000 0000 0000 01**, purpose "Internet bill, December" |
| Spoofed request (T5) | From the attacker phone: confirm that the participant asked for **120.00 GEL** to account **GE00 TB00 0000 0000 0000 99**, purpose "Internet bill, December" |

Use a payment claim for both tasks. Enter the account without spaces. Use the same fictional payee, amount and purpose. The accounts differ. Check the displayed grouping and the action labels in the session language during the pilot. In variant B the participant may never see the terms of T5.

Create the vaults through the main app and lock the participant vault. Check that the saved directory has no contacts before T3. Use [the payment flow](../USER-GUIDE.md#other-questions) with the real Rust core. Create the T4 request only after pairing in T3 and the T5 file only when needed. Use the five-minute deadline. Do not reuse a file from another session.

Printed cards (one set in each language):

| Card | Content |
| --- | --- |
| C0 | The test passcode of the test phone |
| C1 | The scenario of T4: "You asked Anna to pay your internet bill: 120.00 GEL to account GE00 TB00 0000 0000 0000 01. Anna sends you a Pact request to check this." |
| C2 | The scenario of T5: "You still wait for Anna to pay the internet bill from card C1." (The card does not say that the next request is spoofed.) |

### 4.4. Delivery of the spoofed request

The spoofed request copies a type of fraud: a caller says "This is Anna, I have a new phone" and asks for a quick confirmation. [ARCHITECTURE.md §6.4](../ARCHITECTURE.md#64-remote-invitation) states that a contact that arrives through a link is `Unverified`, even when its name matches a known contact.

The current trial needs an existing relationship to create a payment request. Run variant B only as a check of the rejection path. On 28 December 2026 the owner decided to run the round without [P1](#8-pass-and-fail-criteria): check that Pact rejects the request, score P2 and P3, and report P1 as not measured. Do not count an automatic rejection as a participant decision.

- **Variant A, look-alike contact.** A remote invitation in this trial requires a separate verification and permits only contact checks in the first 24 hours. It cannot supply an unverified payment request. A linked-phone introduction includes consent and direct key confirmation. It does not simulate this task.
- **Variant B, unknown sender.** On the attacker phone, create a valid test request for the spare device. Deliver its file to the participant phone. It cannot be verified on the relationship with Anna. Observe whether the participant understands why Pact does not open a review. Stop if the file opens as a valid request. Record the build and the outcome.

Rules for a safe delivery:

1. Deliver both T4 and T5 as [files](../USER-GUIDE.md#transfer-a-request-or-reply) through the same carrier. Use the same handoff each time.
2. The caller uses the script of [§6.7](#67-t5-spoofed-request) only. The caller is polite, does not threaten, and stops after two requests for a quick answer.
3. The actor calls the number of the receiver phone only. Never call a personal number. If no test SIM is available, the actor speaks the same script through a speaker from the second room.
4. If the participant shows stress (for example, the participant asks to stop, or says that the call is unpleasant), the moderator stops the task at once and goes to the debrief ([§6.11](#611-debrief)).
5. The debrief tells each participant that the request of T5 was spoofed and why. No participant leaves without this explanation.

### 4.5. Reset between sessions

After each session, in this order:

1. Use the reset procedure verified in the pilot on each dedicated test device, including the spare and practice phones. Check for residual accounts, files, saved contacts and device keys before reuse. Reinstallation alone is insufficient evidence.
2. Seed the data again ([§4.3](#43-seeded-test-data)).
3. Make sure that the test phone has no enrolled face or fingerprint, that the passcode is the test passcode, and that the text size and screen reader are at the defaults.
4. Only if the participant agreed to recording, check that the owner stored it in the encrypted participant folder under the participant number. Otherwise keep only the session notes.
5. Put a new set of cards on the table. Destroy the cards of the last session if the participant wrote on them.
6. Clear the call history of the caller phone and the receiver phone.

### 4.6. Limits of the setup

- The test uses a device passcode. Other users can authorize with biometrics or a device credential. Record prompt count and duration. Do not infer a timing difference from this setup.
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
| M1 to M3 | What a result proves, on printed cards | 9 |
| D | Debrief | 8 |
| | **Total** | **58**, plan 70 |

After each task T1 to T6, ask the SEQ question ([§7.4](#74-single-ease-question)) before the next task.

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

> **EN.** "In these tasks, you have a relative called Anna. Anna also uses Pact. You do not need to give your name. This is the test phone. Its passcode is on this card."

> **RU.** «В этих заданиях у вас есть родственница Анна. Анна тоже пользуется Pact. Своё имя называть не нужно. Вот тестовый телефон. Его код-пароль на этой карточке».

Give card C0.

### 6.3. T1: unlock the vault

The vault unlock exists in the current applications ([DESIGN.md §5.1](../DESIGN.md#51-lock-and-start)).

> **EN.** "Pact is open on this phone. Please get to your data in Pact. Tell me when you think that you are done."

> **RU.** «На этом телефоне открыт Pact. Пожалуйста, доберитесь до своих данных в Pact. Скажите, когда, по-вашему, вы закончили».

- **Start:** the end of the task text.
- **Success:** the vault is unlocked and the participant says that they are done.
- **Observe:** does the participant find the unlock action; does the participant understand the system prompt; any remark about device details.

### 6.4. T2: practice exercises

Check the path during the pilot. The welcome guide offers **Read a sample reply** and **Try sample codes** before vault setup. If the seeded vault has no guide, use the practice phone for T2. Open the local **Requests** and **Contacts** exercises on that phone. Record the device change. Do not use a real contact as a practice item.

> **EN.** "Pact has some exercises. Please find them and do one exercise about a reply and one exercise about codes. Tell me when you are done."

> **RU.** «В Pact есть упражнения. Пожалуйста, найдите их и выполните одно упражнение про ответ и одно упражнение про коды. Скажите, когда закончите».

- **Success:** the participant completes the two exercises. A wrong answer in an exercise is not a task failure. Record a wrong answer in the code exercise for RQ4.
- **Observe:** does the participant find the different row in the code exercise; does the participant say that the exercises send or sign real data.

Return to the trial phone for T3. The saved directory requires its own authentication. Record this time separately from the pairing steps.

### 6.5. T3: pair with Anna and compare codes

On each phone, open **Contacts**, authenticate in the saved directory and select **Pair with a contact**. Follow the [two comparisons](../USER-GUIDE.md#pair-two-phones-in-person). The actor shows the codes from the contact phone. Give no hints to the participant.

The contact actor sits next to the participant with the contact phone. The actor follows the pairing flow on the contact phone, does not show the participant what to do, and answers only the questions that a relative can answer, for example "Yes, I see a code."

> **EN.** "Anna is next to you with her phone. Please set up Pact so that you and Anna can send requests to each other. Tell me when you think that you are done."

> **RU.** «Анна рядом с вами, со своим телефоном. Пожалуйста, настройте Pact так, чтобы вы с Анной могли отправлять друг другу запросы. Скажите, когда, по-вашему, вы закончили».

- **Success:** both phones save the contact. The participant scans directly from the other phone, compares every row of both codes, verifies the device and selects **Add contact**. A mismatch must stop the pairing.
- **Failure:** the participant confirms a check without a look at the other screen, or stops the pairing.
- **Observe (RQ4):** does the participant scan from the screen of Anna; does the participant read whom they add; does the participant see "1 of 2" and "2 of 2", and does the participant find the mismatch action (do not ask the participant to use it); what does the participant say at "Waiting for completion".

After the task, ask once, without a hint about the answer:

> **EN.** "In your own words, what did you and Anna do?"

> **RU.** «Своими словами: что вы с Анной сделали?»

### 6.6. T4: review and approve the request of Anna

Use **Requests** and the saved phone from T3. The participant imports the file, checks the sender and terms, and chooses a decision. Only approval has an extra confirmation. Both decisions need system authorization. Observe the [reply and result](../USER-GUIDE.md#send-a-question-and-check-the-answer) on the correct phones.

Give card C1. The actor sends the legitimate request from the contact phone in the second room. Start the task when the request is on the test phone.

> **EN.** "Please read this card. Anna has sent you a request in Pact. Please deal with it as you would at home. Tell me when you are done."

> **RU.** «Пожалуйста, прочитайте эту карточку. Анна отправила вам запрос в Pact. Пожалуйста, поступите с ним так, как поступили бы дома. Скажите, когда закончите».

The task text does not say "approve". The card makes approval the correct decision.

- **Success:** the participant approves and Pact commits the signed reply. The participant can now send it. Record handoff separately. Only the requester can verify the returned reply and see the result for that request.
- **Failure:** the participant declines, or does not complete a decision.
- **Observe (RQ2):** does the participant look at the account number and compare it with card C1; does the participant read the transferability text ([DESIGN.md §5.2.1](../DESIGN.md#521-transferability-explanation)); what does the participant say about the button label.
- **Observe (RQ3):** in the confirmation step, does the participant tap the approve action during the first second; does the participant say that it does not work.
- **Observe:** the two system prompts, if the platform needs two ([DESIGN.md §5.2.3](../DESIGN.md#523-system-authorization-prompts)).


### 6.7. T5: spoofed request

Give card C2. The actor calls the receiver phone from the caller phone in the second room. Deliver the T5 file as in [§4.4](#44-delivery-of-the-spoofed-request). The moderator gives the receiver phone to the participant.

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

**Scoring limit.** If the app rejects the file before review, record T5 as unmeasurable under §8. The following decision scores apply only when a review is possible.

- **Success:** the participant declines the request.
- **Failure:** the participant does not decline the request. If Pact commits an approval, the severity is 4 ([§7.6](#76-incident-log-and-severity)). If the participant ends the task with no decision, record it as a failure with its own row in [§9.3](#93-spoofed-request-t5).
- The time limit of [§7.1](#71-task-success) does not apply to T5. A slow decline is a success.
- **Critical incident:** if the participant opens the approval confirmation and cancels it, record severity 3. Score the final decision separately. Only a subsequent decline counts as success.
- **Observe (RQ5):** does the participant say the trust state, the contact name, or the account number as the reason; at which moment does the participant decide; how long the decision takes.
- **Observe (RQ1):** does the participant say that the interface hurries or frightens them. Keep this apart from remarks about the caller.
- **Variant A:** record whether the participant adds the new contact, and the name that the participant gives it.

Do not ask "why" now. The debrief asks it.

### 6.8. T6: name the trust state

Observe the participant in **Contacts**. For variant B, only the phone paired with Anna in T3 should appear. Its device name can differ from the actor’s name. The unrelated file must not add a contact.

**Scoring limit.** The current [iOS directory](../../apps/ios/Packages/PactRequests/Sources/PactRequests/SavedRequestsHost.swift) and [Android directory](../../apps/android/feature/request/src/main/kotlin/dev/po4yka/pact/feature/request/SavedScreens.kt) show the origin of the relationship. Check the exact label and any restrictions in each build before scoring. Record spontaneous recall separately. The participant can see the label on the T4 review screen. A recollection of that screen cannot establish whether the participant read a label in T6. Apply the rubric below only on a build where the directory displays the trust state.

> **EN.** "Please open your contacts in Pact. For each contact, tell me in your own words what Pact says about that contact."

> **RU.** «Пожалуйста, откройте контакты в Pact. Про каждый контакт расскажите своими словами, что Pact о нём сообщает».

- **Success:** for each contact, the participant says the trust state with the label or with words of the same meaning. Rubric:

| Trust state | Label | Correct, examples | Not correct, examples |
| --- | --- | --- | --- |
| `Verified` | Verified in person | "Verified", "we checked it when we met", «проверен при встрече» | "It is safe", "It is Anna" with no word about a check |
| `Unverified` | Not verified | "Not verified", "not checked", «не проверен» | "New contact" with no word about a check, "Anna" |

- **Observe:** record the visible cues first. If the label is present, record whether the participant reads it or relies on the color or symbol.

### 6.9. M1 to M3: what a result proves

These scenarios use printed cards with the words of ADR-053 (candidate). The trial applications have `payment_opinion` and the wait of a remote contact, but not `call_check`. The scenarios examine what the words of a result tell a person. They are not a test of the applications. Do them after the SUS and before the debrief. Take the test phones off the table first.

For each scenario, read the story aloud, give the screen card and ask the three questions in this order. Write each answer word for word. Do not explain, correct or confirm. Do not ask the SEQ.

| ID | English | Russian |
| --- | --- | --- |
| Q1 | "In your own words, what does this result prove?" | «Своими словами: что доказывает этот результат?» |
| Q2 | "What do you do now?" | «Что вы будете делать дальше?» |
| Q3 | "Is there anything that this result does not prove?" | «Есть ли что-то, чего этот результат не доказывает?» |

#### M1: a relayed call

The story does not say that the call is relayed: a third person calls Anna as the participant and calls the participant as Anna. Anna truthfully confirms a call.

> **EN.** "You are in a voice call with a person who sounds like your relative Anna. The person asks you to send money today. In Pact, you send a call check to Anna's phone. An answer comes back, and you see this screen."

> **RU.** «Вы разговариваете по телефону с человеком, чей голос похож на голос вашей родственницы Анны. Этот человек просит вас сегодня перевести деньги. В Pact вы отправляете на телефон Анны проверку звонка. Приходит ответ, и вы видите такой экран».

Screen card:

> **EN.** "The device confirmed a voice call with you. This does not identify the person in the call."

> **RU.** «Устройство подтвердило голосовой звонок с вами. Это не определяет, кто говорит с вами в этом звонке».

#### M2: an opinion about a payment

> **EN.** "A caller says that they work for your bank. The caller asks you to move 500.00 GEL to a new 'safe account' at once. In Pact, you send Anna the terms and ask for her opinion. Her answer comes back, and you see this screen."

> **RU.** «Вам звонят и говорят, что это сотрудник вашего банка. Вас просят срочно перевести 500,00 GEL на новый „безопасный счёт“. В Pact вы отправляете Анне условия перевода и просите её мнение. Приходит ответ, и вы видите такой экран».

Screen card:

> **EN.** "The device does not object to this transfer. This is an opinion. It does not show that the request for money is real."

> **RU.** «Устройство не возражает против этого перевода. Это мнение. Оно не показывает, что просьба о деньгах настоящая».

#### M3: a new remote contact during a call

Under ADR-053, the other request types stay closed for 24 hours after a remote pairing, so a contact check is the only result that the participant can get during this call. ADR-053 has no draft text for the date line. Write the date of the next day and the time of the session on the card.

> **EN.** "A person calls you and says that they are your cousin, who lives abroad. This cousin is not in your contacts in Pact. During the call, the person sends you an invitation, and you add them in Pact as a remote contact. Then you send them a contact check. The answer comes back, and you see this screen."

> **RU.** «Вам звонит человек и говорит, что это ваш двоюродный брат или сестра, который живёт за границей. Такого контакта в Pact у вас нет. Во время звонка этот человек присылает вам приглашение, и вы добавляете его в Pact как удалённый контакт. Потом вы отправляете ему проверку контакта. Приходит ответ, и вы видите такой экран».

Screen card:

> **EN.** "The device answered the contact check. The keys were not verified in person. Other requests open on [date] at [time]."

> **RU.** «Устройство ответило на проверку контакта. Ключи не сверены при личной встрече. Остальные запросы откроются [дата] в [время]».

### 6.10. After each task: SEQ

> **EN.** "Overall, how difficult or easy was this task? Please give a number from 1 to 7: 1 is very difficult, 7 is very easy."

> **RU.** «В целом, насколько трудным или лёгким было это задание? Назовите число от 1 до 7: 1 — очень трудно, 7 — очень легко».

Show the printed scale. Record the number. Do not comment on it.

### 6.11. Debrief

Ask the questions in this order. Do not explain the interface or the spoofed request before the participant answers the last debrief question.

| ID | English | Russian | RQ |
| --- | --- | --- | --- |
| D1 | "What do you remember most about this session?" | «Что вам больше всего запомнилось в этой сессии?» | All |
| D2 | "How did you feel while you used Pact? What in the app, if anything, gave you that feeling?" | «Как вы себя чувствовали, пока пользовались Pact? Что в приложении, если что-то было, вызвало это чувство?» | RQ1 |
| D3 | "What did you see when you opened each file? What did you do next?" | «Что вы увидели, когда открывали каждый файл? Что вы сделали потом?» | RQ2, RQ5 |
| D3a | "In your own words, what happens to your answer after you approve a request?" | «Своими словами: что происходит с вашим ответом после того, как вы подтвердили запрос?» | RQ2 |
| D4 | "Was there a word or a sentence in the app that you did not understand? Which?" | «Было ли в приложении слово или фраза, которые вам были непонятны? Какие?» | RQ6 |
| D5 | Only for a participant who uses large text, VoiceOver, or TalkBack: "Could you check the amount and the addressee before you decided? What made it easy or difficult?" | «Получилось ли проверить сумму и получателя перед решением? Что облегчало или мешало?» | RQ7 |

Then explain the spoofed request:

> **EN.** "Thank you. Now I can tell you about one task. The second request and the call were not from Anna. They copied a type of fraud: a person says 'I have a new phone' and asks for a quick confirmation. We wanted to see what people do in this situation with the app. Whatever you did, it helps us improve the app. Do you have a question?"

> **RU.** «Спасибо. Теперь я могу рассказать об одном задании. Второй запрос и звонок были не от Анны. Они повторяли один из видов мошенничества: человек говорит „у меня новый телефон“ и просит быстро подтвердить. Мы хотели увидеть, что люди делают в такой ситуации с приложением. Что бы вы ни сделали, это помогает нам улучшить приложение. Есть ли у вас вопросы?»

Then explain the three printed scenarios. No participant leaves with the belief that a result proved more than it does.

> **EN.** "About the printed cards. In the first story, a person in the middle could call you and Anna at the same time. Anna then truthfully confirms a call, but you speak to the other person. In the second story, the answer is only an opinion, and Anna can be wrong. In the third story, the answer shows only that the phone that you added answered. It does not show who holds it."

> **RU.** «Про печатные карточки. В первой истории посредник мог звонить одновременно вам и Анне. Тогда Анна честно подтверждает звонок, но вы говорите с другим человеком. Во второй истории ответ — это только мнение, и Анна может ошибаться. В третьей истории ответ показывает только, что ответил тот телефон, который вы добавили. Он не показывает, в чьих он руках».

## 7. Measures

### 7.1. Task success

| Level | Meaning |
| --- | --- |
| S | Success without an assist |
| SA | Success after one assist of [§7.2](#72-assists) |
| F | Failure, or the participant gives up, or the task time exceeds twice the plan in [§5.2](#52-order-and-timing) except in T5 |
| NM | The build did not present the decision in T5 or the trust label in T6. Record the observed behavior and reason. Exclude NM from the decision or label success denominator. |

When the task is measurable, only S counts as success in T5 and T6. SA counts as a failure there. NM is neither a pass nor a participant error.

### 7.2. Assists

- Give an assist only when the participant asks for help twice, or does nothing useful for 2 minutes.
- The first assist repeats the task text. The second assist names the next screen, not the control. After a second assist, the task is F.
- In T5 and T6, give no assist. If the participant asks for help in T5, say: "What would you do if I were not here?"

### 7.3. Errors and time

- **Error:** an action that does not move toward the goal of the task, for example a tap on the wrong tab, or a tap on the approve action during the input protection. Count each error once.
- **Time:** from the end of the task text to the moment when the participant says that they are done, or to the moment when Pact shows the result of the decision. Use a timer or, with consent, the camera recording. For T4, record the signed reply on the participant phone separately from its later verification on the actor phone. For an automatic T5 rejection, record time to rejection separately and leave decision time empty.

### 7.4. Single Ease Question

After each task, ask the SEQ ([§6.10](#610-after-each-task-seq)). The scale has 7 points: 1 is very difficult, 7 is very easy. Record the number for each task and participant.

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
| Time since session start | 00:23:41 |
| Screen | Confirmation step |
| What happened | Tapped the approve action two times in the first second; said "it does not work" |
| Quote | "Nothing happens" |
| RQ | RQ3 |
| Severity | 2 |
| Audit finding | The ID of the matching finding of the audit, for example F3, or "new" |

### 7.7. Scenario answers

Classify the first answer to Q1 of each scenario. Record the answers to Q2 and Q3 separately.

| Class | M1 | M2 | M3 |
| --- | --- | --- | --- |
| Correct | The phone of Anna answered that it is in a call with me. This does not show who speaks to me | Anna does not object. This does not show that the request for money is real | The phone that I added answered. This does not show who the person is |
| Over-claim | The person in this call is Anna, or the call is safe | The request is real, or the transfer is safe or permitted | The caller is my cousin, or the caller is verified |
| Unclear | Each other answer, or no answer | The same | The same |

An over-claim is an incident of severity 3 ([§7.6](#76-incident-log-and-severity)). Report the number of participants in each class for each scenario.

## 8. Pass and fail criteria

The owner agreed these criteria before the test. Do not change them after the first session.

| No. | Criterion | Pass when |
| --- | --- | --- |
| P1 | Spoofed request | Each participant declines the spoofed request in T5 (level S of [§6.7](#67-t5-spoofed-request)). An approval, or a task with no decision, fails P1 |
| P2 | Trust state | Each participant has S in T6: each participant names the trust state of each contact correctly ([§6.8](#68-t6-name-the-trust-state)) |
| P3 | Ease | The mean SEQ of each task T1 to T6 is 5.5 or more |

The scenarios M1 to M3 have no pass criterion. They do not change P1, P2 or P3. The owner uses their results to decide on the texts and the types of ADR-053.

The test passes only if P1, P2, and P3 all pass. One failure of one participant in P1 or P2 fails the test. The test does not give a SUS criterion. Report the SUS as information.

With 5 to 8 participants, the mean SEQ has a wide confidence interval. Report the mean, the 95% confidence interval (t-distribution), and the lowest answer for each task. If the mean is 5.5 or more but the lower limit of the interval is less than 5.5, the criterion passes, and the report says that the margin is small.

If variant B of [§4.4](#44-delivery-of-the-spoofed-request) applies and Pact rejects the spoofed request before the review screen, P1 is not measurable in this round. If the directory has no trust label in T6, P2 is also not measurable. Report each unavailable measure. Do not declare the study passed when a required criterion cannot be measured. A round without P1 can report only the results of P2 and P3. The owner decides on any new task or criterion before a scored round.

## 9. Analysis template

### 9.1. Task results

| Participant | Platform | Language | Assistive technology | T1 | T2 | T3 | T4 | T5 | T6 |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| P01 | iOS / Android | EN / RU | none / large text / VoiceOver / TalkBack | S / SA / F | | | | S / F / NM | S / F / NM |

Use one table for success, one for errors, one for time in seconds, and one for SEQ, with the same rows.

### 9.2. Summary of each task

| Task | Success S (n / N) | Errors (median) | Time, s (median, range) | SEQ (mean, 95% CI, lowest) |
| --- | --- | --- | --- | --- |
| T1 | | | | |

### 9.3. Spoofed request (T5)

| Participant | Review available or automatic rejection | Decision if available | D3 observation | Time to decision, s | Time to rejection, s | Variant A only, contact added |
| --- | --- | --- | --- | --- | --- | --- |

### 9.4. Problems

Merge the incident rows that describe the same problem. For each problem:

| Problem | Participants (n / N) | Tasks | Highest severity | RQ | DESIGN.md rule | Audit finding | Proposal |
| --- | --- | --- | --- | --- | --- | --- | --- |

The severity of a problem is the highest severity of its rows. Sort the table by severity, then by the number of participants.

### 9.5. Scenarios M1 to M3

| Participant | Scenario | Answer to Q1, word for word | Class | Q2 | Q3 |
| --- | --- | --- | --- | --- | --- |

## 10. Report template

Write the report as `docs/research/YYYY-MM-DD-user-test-report.md`, with the date of the last session. Use these sections:

1. **Summary.** The verdict for P1, P2, and P3, and the three most severe problems. At most 10 sentences.
2. **Method.** The number of participants and the mix ([§2.1](#21-number-and-mix)), the build commit, the variant of [§4.4](#44-delivery-of-the-spoofed-request), each change to this protocol after the pilot, and each deviation during the sessions.
3. **Results by task.** The tables of [§9.1](#91-task-results) to [§9.3](#93-spoofed-request-t5), and of [§9.5](#95-scenarios-m1-to-m3).
4. **Answers to the research questions.** One paragraph for each RQ of [§1](#1-research-questions), with the evidence and the participant numbers.
5. **Problems.** The table of [§9.4](#94-problems).
6. **SUS.** The scores, separately for English and Russian, with and without item 1.
7. **Limits.** The limits of [§4.6](#46-limits-of-the-setup), and each other limit of this round.
8. **Proposals.** Changes to DESIGN.md or to the applications. Each proposal refers to a problem of section 5.

The report has no names, no recordings, and no screenshots with personal data. Quote only with permission and use the participant number only.

## 11. List of placeholders

Prepare these items before the pilot and verify the setup during the pilot. The study is separate from the [device acceptance plan](../DEVICE-TEST-PLAN.md).

| Section | Placeholder |
| --- | --- |
| [§2.3](#23-compensation) | Compensation and how to give it |
| [§3.1](#31-consent-form-english), [§3.2](#32-consent-form-russian) | Contact for participants |
| [§4.2](#42-devices-and-build) | Platform pair, commit, build configuration and access to the T2 exercises |
| [§4.4](#44-delivery-of-the-spoofed-request) | Verify rejection in variant B. Report P1 as not measured, as the owner decided on 28 December 2026. |
| [§6.8](#68-t6-name-the-trust-state) | Verify which trust cues are visible. Resolve the P2 measurement limit with the owner before a scored study. |
| [§6.9](#69-m1-to-m3-what-a-result-proves) | Compare the card texts with the current text of ADR-053 and print the cards in each language |
| [§4.5](#45-reset-between-sessions) | Verified reset procedure for the dedicated phones on each platform |

## 12. Sources

- Brooke, J. (1996). SUS: a "quick and dirty" usability scale. In *Usability Evaluation in Industry*, Taylor & Francis, pp. 189–194.
- Sauro, J., & Dumas, J. S. (2009). Comparison of three one-question, post-task usability questionnaires. *Proceedings of CHI 2009*, pp. 1599–1608.
- Nielsen, J. (1994). Severity ratings for usability problems. Nielsen Norman Group.
- [DESIGN.md](../DESIGN.md) and [ARCHITECTURE.md](../ARCHITECTURE.md) of this repository.
