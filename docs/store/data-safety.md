# PhotoPorter — Data Safety / App Privacy answers

Privacy URL: https://joshlabs.app/photo-porter/privacy/  
Contact: hello@joshlabs.app  
Developer: JoshLabs · Joshua Zeng

## Collected / processed (on-device + LAN only)

| Data type | Collected? | Shared? | Purpose |
|-----------|------------|---------|---------|
| Photos / videos / files | No (LAN device→device only; JoshLabs never receives) | No | — |
| App activity / ledger | No (on-device only) | No | — |
| Pairing token | No (on-device only) | No | — |
| Account / personal info | No | — | — |

## Encryption
Data in transit on LAN uses HTTP on the private network (cleartext by design for LAN). Not transmitted to JoshLabs servers.

## Account deletion
No account. Uninstall clears on-device ledger/settings.

## Play Data Safety
- Form CSV: `docs/store/play-data-safety-no-collect.csv` (uploaded via API)
- Answer: **does not collect or share** required user data types — LAN device→device only; JoshLabs never receives data
- Privacy policy URL still required in App content: https://joshlabs.app/photo-porter/privacy/

## Play notes
- `MANAGE_EXTERNAL_STORAGE` is used only so optional auto-delete of gallery originals can work after ACK. Justify as core for “delete after confirmed copy,” or remove before Play if review friction is too high.
- Foreground service: specialUse for active transfer while app is open.
- Camera: QR pairing only.

## App Store privacy labels
- **Data Not Collected** — same reasoning as Play.
- Privacy Policy URL: https://joshlabs.app/photo-porter/privacy/
