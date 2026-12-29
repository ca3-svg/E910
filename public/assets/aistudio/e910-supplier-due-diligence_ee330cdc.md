# E910 Supplier Due-Diligence Checklist

**Status:** Draft questions for Shaun to review/use with the supplier. Not sent. No device or account was connected. The answers below are intentionally blank; supplier statements remain claims until supported by unit-specific evidence.

**Known from the project notes:** Product name E910; supplier named as Besteye HK Co., Limited / Shenzhen Besteye Tech Co., Limited; shipment and delivery are not confirmed; exact hardware revision and firmware are unknown. Supplier materials reportedly describe a BLE SDK, processed data access without the supplier cloud, no standard-SDK raw PPG/ECG access, and an algorithm-based blood-pressure estimate. These details need verification against the delivered unit and exact SDK package.

**Public-source identity check:** The current public Besteye pages located during review describe Shenzhen Besteye Tech as a sourcing/OEM partner and surfaced an E900/SBW-101 page, not a page establishing the ordered E910. E910 pages under SWL Technology and a HKTDC listing identify other supplier names. These results do not establish who makes the ordered unit or that the listings describe the same hardware. See the dated [evidence note](../device-source-evidence.md#public-e910besteye-identity-check--2026-12-17).

The [Veepoo protocol note and supplied MQTT protocol PDF](../device-source-evidence.md#veepoo-mqtt-protocol-pdf-in-the-project-folder) remain a continuing reference for questions about cloud, location, raw-data paths, protocol fields, and data-flow risks. They describe a different named manufacturer and are not evidence about E910 behavior or compatibility.

The user has also supplied photos of the [device-provided quick manual](e910-smartband-quick-instruction-manual-transcription.md), which names “G Band” and lists Bluetooth 5.3+ requirements. This is a useful lead for identifying the companion app and stated functions, but the visible pages do not identify the E910 model or prove app/package, SDK, hardware, or firmware compatibility. Verify exact identities against the delivered unit and supplier materials.

## Questions to resolve before integration

| Area | Question for supplier | Evidence to request | Status / notes |
|---|---|---|---|
| Unit identity | What exact model code, hardware revision, sensor configuration, firmware build, and manufacturing date will be delivered? How can each be read from the unit or app? | Label photos, device information screen, version command or SDK method | Not asked |
| Supplier/product identity | Which legal entity manufactures this exact unit, and which entity maintains its firmware, SDK, app, and any server? | Written support/contact and product ownership statement | Not asked |
| Chain of supply | What is the name and address of the factory that will make this batch? What is the relationship among the seller, Besteye HK, Shenzhen Besteye Tech, the E910 brand/model owner, and the factory? Do the attached model label, packaging, and SKU correspond to the item already ordered? | Written entity relationship, exact factory identity, invoice/packing SKU, unit-label and packaging photos | Not asked |
| SDK identity and terms | What is the exact SDK package name, version, checksum, supported Android/API versions, license, permitted personal use, update policy, and support period? | SDK archive, documentation, license, release notes, demo app/source if available | Not asked |
| Companion app identity | What is the exact app-store URL, Android package ID/iOS app ID, publisher/legal entity, current version, and privacy-policy URL for this E910 unit? Is it the Shenzhen Veepoo G Band app (`com.vpgband.app`) or another app with the same display name? | Store links and identifiers tied to E910 manual/SKU | Not asked |
| App account and storage modes | Is account creation optional? If no-account or local mode exists, where are measurements, profile data, and device identifiers stored? What leaves the phone/device when logged in, and where is it stored? | Data-flow diagram and written mode-by-mode data table | Not asked |
| App privacy disclosures | Explain the data types, location behavior, retention, sharing, deletion, and data residency described by the policy for this exact app build. Reconcile differences between the applicable privacy policy and Google Play/Apple disclosures. | Current original and translated policy, store disclosures, retention/deletion procedures | Not asked |
| App permissions | Which Android/iOS permissions are required for BLE pairing and data sync, and which are optional (location, contacts, phone, notifications, camera, media)? Which functions stop if each is denied? | Permission-by-feature matrix for exact app version | Not asked |
| Local operation | Can the device be paired and historical data retrieved using the SDK with internet disabled and no vendor account/login? Which functions fail in that mode? | Reproducible offline demo steps and field list | Not asked |
| Network behavior | Does the SDK or companion app send data, identifiers, diagnostics, or crash reports to any server by default? List domains/IPs, data fields, purpose, location, retention, and opt-out controls. | Data-flow diagram, privacy policy, server list, written field-level statement | Not asked |
| Data path and credentials | Is data read only over BLE, or does the device/app configure MQTT or another server? Are server credentials stored on the device? How are credentials protected, changed, and revoked? | Protocol documentation and credential lifecycle description | Not asked |
| Field catalog | For each field, is it live, spot, periodic, manually triggered, summarized, or historical? Provide exact name, type, unit, sampling cadence, quality flags, and model/firmware support. | Versioned field/schema table and fabricated sample responses | Not asked |
| History and gaps | How much history is retained on-device and in the app? Can it be backfilled after the phone is offline or disconnected? How are gaps, duplicate records, clock resets, and partial sync reported? | Retention limits, pagination and sync behavior, sample timeline | Not asked |
| Time semantics | Are timestamps UTC, epoch, device-local, or phone-local? What timezone/offset is included? What happens after travel, timezone changes, daylight-saving transitions, or an incorrect device clock? | Timestamp specification and fabricated examples | Not asked |
| ECG and raw signals | Does the standard SDK expose an ECG waveform, sampled signal, summary, or only a result label? Confirm whether PPG/ECG raw samples are unavailable, and whether any separate permission or firmware is required. | Field-level response examples, sampling units, limitations | Not asked |
| BP estimate | What exactly is returned (values, units, timestamp, method, confidence/quality indicator)? Which exact E910 revision/firmware supports it, and what validation evidence applies to that exact configuration? | Technical method summary, validation report, limitations and intended-use statement | Not asked |
| Location and nearby networks | Does this unit, SDK, or app collect GPS, Wi-Fi access-point identifiers, cell/base-station identifiers, or location inferred from them? Are any enabled by default or transmitted? Can each be disabled independently? | Field list, defaults, settings screens, data-flow explanation | Not asked |
| Security | How are pairing authenticated, BLE traffic protected, stored data protected, SDK updates signed, and vulnerabilities reported? Are device/app logs or exports likely to include sensitive values? | Security architecture summary, update policy, vulnerability contact | Not asked |
| Data control | How can all app/cloud data be exported and deleted? What remains in backups after deletion, and for how long? | Export format, deletion steps, retention schedule | Not asked |
| Compatibility | Which demo/sample app can verify fields and history on this exact hardware and firmware without creating a vendor account or enabling cloud sync? | Runnable demo and compatibility matrix | Not asked |
| Configuration match | Do all technical materials, SDK documentation, sample responses, and feature claims apply to this exact E910 hardware/firmware configuration and this production batch? Identify any optional sensors, app versions, or firmware branches. | Signed or attributable configuration matrix tied to SKU and revision | Not asked |

## Decision rule

Keep E910 integration **unverified and off** until the delivered unit identity and SDK version are recorded, field and timestamp behavior are demonstrated with fabricated data, cloud/network and location behavior are explicit, and the project owner separately approves any named account, destination, or live device access. A supplier answer alone does not validate sensor accuracy. Do not use device estimates for diagnosis, medication decisions, or as a substitute for a validated instrument.

## Evidence record

| Evidence item | Version/date | Source or file | Verified against delivered unit? | Notes |
|---|---|---|---|---|
| Supplier technical materials | Not recorded here | Supplier email/materials noted in project conversation | No | Exact file/version and scope not captured |
| Delivered unit identity | Pending delivery | To be recorded after delivery | No | Do not infer from product name alone |
| SDK package and terms | Pending | To be recorded if provided | No | Preserve version and checksum |
| Fabricated SDK response samples | Pending | To be requested/created without personal data | No | Keep source, timestamp, unit, and quality metadata |

No supplier contact, device pairing, account access, cloud request, or data transfer is authorized by this checklist.
