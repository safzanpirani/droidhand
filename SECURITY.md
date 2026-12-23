# Security

Please report a fault in private: open the [Security tab](https://github.com/safzanpirani/droidhand/security) of this repository and choose "Report a vulnerability". Do not open a public issue for it.

Say which version you used and what somebody could do with the fault. Steps that show it help most.

These count as faults:

- an app on the phone that gets an answer from droidhand, or answers in its place,
- a control that is pressed, or text that is typed, on a locked phone,
- a press on something that `never` rules out, or agreement to a permission that Android asks for,
- what a password field holds, shown in a listing,
- a control that sends, buys, deletes or grants something and is pressed although another name was asked for.

Whoever can use adb with a phone can also use droidhand. That is how it is meant, and the README says so.

Fixes go into the newest version only.
