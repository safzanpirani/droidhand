# Contributing

Bug reports and small fixes are welcome. Please open an issue before you start on something larger, so that nobody works for nothing.

- droidhand drives the screen of an Android phone. The most useful report has the request, the whole answer and what was really on the screen. Take out names and texts that are private.
- `sh phone/test.sh` tests the listing and needs a JDK only. `sh examples/packing-list/run.sh` runs the example on a connected phone or emulator. Say in the pull request which phone and Android version you used.
- machand, winhand and droidhand share one [protocol](https://github.com/safzanpirani/winhand/blob/main/docs/protocol.md). A change to requests or answers has to fit all three.
- Code taken from another project needs its licence in the notices.

By contributing you agree that your work is licensed under MIT and Apache-2.0, like the rest.
