# Flow Rust 0.7 rollback instructions

1. Keep the supplied `FlowRust-0.6.apk` and original `Flow-luncher-main.zip` unchanged as the rollback point. This development process extracts and edits a separate worktree.
2. Before installing a locally built 0.7 APK, export the Flow layout from **Flow → Backup & restore**. Confirm the JSON backup exists outside the app's private storage.
3. If the 0.7 APK uses a different signing certificate, Android will not install it as an update to 0.6. To roll back, switch the Android default Home app to another launcher, uninstall the locally built Flow package, and install the original 0.6 APK.
4. Open Flow 0.6 and restore the exported JSON backup if needed. External Android widgets may need to be rebound through **Widgets → On home**.
5. Do not delete the original ZIP or APK until the replacement has passed device testing and the backup has been checked.

## Original baseline checksums

- `Flow-luncher-main.zip`: `2ce827191e09ad4992df064e3bae256557390d9d2e263dc9f5be2238d4c04a97`
- `FlowRust-0.6.apk`: `9481b9cc34ee15f6e3bec328168c00988629ab460a226e61319781ddb23ca4b1`
