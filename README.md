# MusePipe

Personal Android app: log into your own Muse account in a WebView bridge and,
with your consent, let Muse's action-JSON replies drive your own phone through
an Android accessibility service (tap, swipe, type, open app, read screen).

- Sensitive apps (bank/payment/password/authenticator) are blocked.
- This is not official Muse gadget/phone pairing.
- CI builds an unsigned APK; the owner signs it locally with the house key
  before installing. Do not install the unsigned CI asset directly.

## v0.2.0
- Multi-step plans (up to 10 actions per reply, sequential, 450ms apart)
- Pause kill-switch and in-app confirmation for risky actions
- Long-press, scroll, wait, recents and notifications actions
- Loop guard (20 steps per command, repeat stop), log copy/clear, quick commands
