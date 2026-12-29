# Personal AI Health Coach — Project Charter

**Status:** Working charter for exploration in Google AI Studio; not an approved product specification or build plan.  
**Intended user:** One person, for personal use.

## The problem

I want to be more proactive about my health. I am 55 and finding it harder to manage my health as I get older. I am dealing with ongoing weight gain and want to improve fitness, energy, mood, pain, and what I describe as inflammation. I also want to understand allergies and reactions to food and the environment, and identify physical or psychological factors that may make things harder.

The relevant information is scattered across devices, apps, files, personal observations, and possibly medical records. It is difficult to keep up with tracking, see how things change over time, or prepare a useful account of what has been happening. Everyday variation is expected; the aim is to gather enough context over time to explore possible patterns rather than judge a single reading or day.

## Mission

Create a private, personal AI health coach that helps me bring my health information together, understand changes and possible patterns, and follow through on practical actions I choose. It should be encouraging and learn my history, routines, preferences, and prior observations well enough to offer relevant support while keeping its reasoning, sources, and uncertainty visible. It should help me prepare useful summaries and questions for healthcare appointments.

The coach should help me see and think clearly. It should not claim to know me better than I know myself, decide what a pattern means without showing its evidence, or take control away from me.

## High-level approach

At a broad level, the project may bring information from devices, apps, files, and personal notes into one owner-controlled place. It should retain where each item came from and when it was recorded, then help me review information across relevant context such as sleep, activity, food, symptoms, medications, environment, location, timezone, and routines. An AI coach can use that context to explain trends, raise questions or possible connections, and support user-chosen next steps. I should be able to inspect, correct, and add to the information and decide what to do with the coach’s output.

The first device case is the E910 smartband used with G Band on a Pixel 6. Other relevant sources include Vitafit scale information, Dexcom G7 records supplied as CSV files, and health documents such as medical records, DNA records, and blood tests. Future sources may be considered when useful. The exact data available from each source is unknown until checked against the supplied device, app, and documentation.

An Android experience may help gather or transfer information from the phone and supported devices; a web experience may help review records, trends, and coaching. This is a direction for exploration, not a required design. The implementation approach, integrations, and division of responsibilities between those experiences are open for the development process to work out.

## What success looks like

- Relevant health information is easier to find together, with source, date/time, units, and important limitations visible.
- I spend less effort collecting and piecing together information.
- I can explore changes over time and see what data supports a possible pattern, including missing or conflicting information.
- The coach’s support feels relevant, encouraging, and grounded in what I have chosen to track.
- I can choose practical next steps and review whether I followed through, without pressure or blame.
- I can prepare a concise, useful, source-linked summary and questions for a healthcare appointment.
- Over time, I can review my chosen indicators—such as weight, activity, energy, mood, pain, and perceived inflammation—without assuming the project caused any change.

The desired personal direction is to feel slimmer, happier, more active, and more energetic, with less pain and perceived inflammation. These are hopes, not guaranteed outcomes or proof of the system’s effectiveness. Measures, targets, timeframes, and tracking effort should remain flexible and be decided later.

## Safety and trust principles

- Treat consumer sensor readings as estimates unless their measurement status is established. Keep raw signals, device-processed values, user observations, and clinical records distinguishable.
- Preserve provenance, timestamps, units, and uncertainty. Do not infer cause from correlation or from incomplete records.
- Do not diagnose, recommend medication changes, or replace professional care. Make it clear when symptoms, concerning changes, or unanswered clinical questions belong with a clinician.
- Keep the user in control of what is tracked, what is remembered, which suggestions to try, and what is shared.
- Treat access to health information as private to the user. Keep it out of public code repositories and do not connect accounts or devices without the user’s decision.

## Context and reference material for exploration

These materials are background evidence and starting points, not instructions to copy an implementation. Confirm applicability to the exact device and version.

- E910 manual photos and computer-readable transcription: [manual transcription](Devices/e910-smartband-quick-instruction-manual-transcription.md), [photo 1](Devices/e910-manual-photo-01.png), [photo 2](Devices/e910-manual-photo-02.png).
- E910 supplier claims and items to verify: [supplier due-diligence notes](Devices/e910-supplier-due-diligence.md).
- Veepoo protocol document supplied for reference: [MQTT Communication Protocol V1.16 PDF](Devices/Veepoo/Veepoo%20MQTT%20Communication%20Protocol%20Documentation%20%E9%80%9A%E8%AE%AF%E5%8D%8F%E8%AE%AE%E6%96%87%E6%A1%A3%20V1.16%282%29.pdf). Its relationship to this E910 is not yet established.
- Public Veepoo Android BLE SDK reference: [HBandSDK Android BLE SDK](https://github.com/HBandSDK/Android_Ble_SDK). Public documentation describes some device-dependent functions; it does not prove that they are available on this E910, and package access or terms may need confirmation.
- Current source evaluations: [Vitafit and Health Connect](Devices/vitafit-health-connect-evaluation.md) and [Dexcom G7 CSV](Devices/dexcom-g7-clarity-csv-evaluation.md).
- Broader project context: [existing project charter](project-charter.md), [source evidence](device-source-evidence.md), and [G Band/E910 access plan](gband-e910-direct-access-plan.md).

## Open by design

This charter sets the purpose and direction. It does not select a technology stack, data schema, AI provider, specific device integration, exact feature list, or development sequence. The development work should use the goal and reference material to propose those choices, explain tradeoffs and gaps, and make uncertain device capabilities explicit for review.
