# Source attribution

All files in this package and matching tests are GPL-3.0-only.

- Libretto, commit `76dc1341280a80414e8465d43596faa5dfd5e0b0`, `app/src/main/java/io/github/andrepaim/libretto/ai`: OAuth, AuthSession, ChatGptAccount, Account (renamed AccountController), LoopbackCallbackServer, TokenVault, TokenEnvelope, IdentityVerifier, AiProblem; matching OAuth, AuthSession and LoopbackCallbackServer tests. Libretto in turn credits DistillPod commit `8b204f715d3d175b49089420c0f31e17b79effee`.
- DistillPod episode-web worktree, commit `29f635208fc6e6848cc10a856e64c91defbc1ab3`, `app/src/main/java/dev/distillpod/android`: SubscriptionProvider, ResponseStream, WebAnswer; corresponding SubscriptionProvider, ResponseStream and IdentityVerifier tests. URL validation derives from core ShowNotes.safeUrl.
- Parallax adaptations: package, app registration name and private storage aliases; Account facade and SignInService; standalone URL validation; blank/refused completion rejection; plain JVM tests.

Original projects: https://github.com/andrepaim/libretto and https://github.com/andrepaim/distillpod.
