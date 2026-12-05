# Fingerprint routing — feasibility audit

**Status: research only. Nothing in this document is implemented.**
Audited against SecondSpace 1.9.0 (module + hook + companion app).

Goal examined: *thumb → main Android user (0), index → Space 2 (user 11), decided by
which enrolled finger the sensor recognised.*

---

## Verdict

Not feasible with the current architecture (an LSPosed module scoped to
`com.android.systemui`), for three independent reasons:

1. **The identifier is not delivered.** The fingerprint HAL's per-finger id (`fid`)
   is consumed in `system_server`. By design it is dropped at every boundary that
   leads to SystemUI or to an app.
2. **The answer arrives after authentication.** Which finger matched is only known
   once the match succeeds — and a successful match on the keyguard is exactly
   what marks user 0 as biometric-authenticated and dismisses its keyguard. "Index
   finger → Space 2" would therefore unlock the main space first.
3. **The security model forbids it.** Android keeps matching inside the TEE and
   exposes only success/failure. Per-finger identity is not part of any public
   API, and the platform documentation explicitly discourages associating a
   specific finger with an operation.

The rest of this document is the evidence, what it would take to change the
answer, what is device-specific about it, and how to verify on the real phone.

---

## 1. What SecondSpace can observe today

The hook runs inside `com.android.systemui` (LSPosed scope is literally
`com.android.systemui`, see `hook/res/values/arrays.xml`). It hooks the PIN
submission path:

| Hook point | Class / method | Why |
|---|---|---|
| PIN submission | `KeyguardSecPinBasedInputViewController#verifyPasswordAndUnlock()` (plus `KeyguardSecAbsKeyInputViewController`, `KeyguardAbsKeyInputViewController`, `KeyguardPinViewController`, …) | Called with the entered PIN, *before* stock verification |
| PIN text | `BaseSecPasswordTextView#mText` | Reads the digits the user typed |

Nothing in the module touches the biometric stack. That matters, because the
guarantee the PIN path gives — *a wrong PIN reveals neither space* — comes from
the hook deciding **before** verification and setting the method result to `null`
(`Hook.onVerify`). That ordering is what fingerprint routing cannot reproduce.

---

## 2. Layer by layer: does an enrolled-finger identity reach SystemUI?

| Layer | Callback / type | Carries the finger id? | Evidence |
|---|---|---|---|
| Vendor HAL (HIDL/AIDL) | `IBiometricsFingerprint.onAuthenticated(devId, fid, gid, hat)` | **Yes** | `hardware/interfaces/biometrics/fingerprint/2.1/default/BiometricsFingerprint.cpp` (`onAuthenticated(fid=%d, gid=%d)`) |
| `system_server` — sensor service | `BiometricAuthenticator.Identifier` (`Fingerprint.getId()`) | Yes, internally | `FingerprintService` receives the HAL result |
| `system_server` — biometric broker → client | `IBiometricSensorReceiver.onAuthenticationSucceeded(int sensorId, byte[] token)` | **No** | `services/core/java/com/android/server/biometrics/BiometricService.java` |
| `FingerprintManager.AuthenticationResult` (legacy) | `getUserId()`, `isStrongBiometric()`; `getFingerprint()` is `@hide` | **No** — the result is built as `new Fingerprint("", 0, 0L)` | `services/.../fingerprint/FingerprintService.java` |
| `BiometricPrompt.AuthenticationResult` (public, API 28+) | `getAuthenticationType()`, `getCryptoObject()` | **No** — the constructor passes `null /* identifier */` with the comment *"Identifier and userId is not used for BiometricPrompt."* | `core/java/android/hardware/biometrics/BiometricPrompt.java` |
| SystemUI keyguard | `KeyguardUpdateMonitor.onFingerprintAuthenticated(int userId, boolean isStrongBiometric)`; callbacks `onBiometricAuthenticated(int userId, BiometricSourceType, boolean isStrong)` | **No** — `userId` is the Android user, not the finger | `packages/SystemUI/src/com/android/keyguard/KeyguardUpdateMonitor.java` |
| SystemUI UDFPS (pre-auth touch) | `onAcquired(sensorId, acquireInfo)` | **No** — only "finger down / up / image quality", never identity | `packages/SystemUI/src/com/android/systemui/biometrics/UdfpsController.java` |

Conclusion: the value this design needs exists only *below* the client boundary.
A SystemUI hook can observe that *a* fingerprint authenticated for *a* user, and
that is all. There is no field to read, because the framework constructs the
client-side result with a blank identifier.

This is not an accident of one Android version. The same pattern repeats in the
Android 10 through 16 sources above (the deprecated `FingerprintManager` path,
the current `BiometricPrompt` path, and the internal biometric service).

---

## 3. Why a deeper hook would still not meet the product requirement

Suppose the module also hooked `system_server` (LSPosed can be scoped to
`android`, and this is technically possible) and read the HAL's `fid`. The
ordering problem remains:

1. The user touches the sensor.
2. TEE matches the sample and returns `fid` **only on success**.
3. `KeyguardUpdateMonitor.onFingerprintAuthenticated()` records
   `mUserFingerprintAuthenticated.put(userId, …)`,
   `TrustManager.unlockedByBiometricForUser()` runs, and
   `BiometricUnlockController` starts wake-and-unlock.
4. Only now could a hook learn "that was the index finger" and request a switch
   to user 11.

By step 4 the main space is already unlocked: its keyguard was dismissed, its
credential-encrypted storage was unlocked with the biometric token, and the
success was reported to device policy. Suppressing the UI afterwards does not
undo any of that. On returning to user 0 the phone would still be past its
lock screen.

Compare with the PIN path, where the decision happens *before* verification and
nothing is ever verified or recorded for the wrong space. That property — a
wrong entry cannot reveal the other space — is the core of SecondSpace's threat
model and is why PIN routing works at all.

To route *before* authentication, the keyguard would have to learn which finger
is on the sensor before a match happens. Android deliberately does not allow
that: matching must occur inside the TEE, and only a pass/fail result is
released. See also the AOSP biometric HAL guidance ("raw biometric data or
derivatives … never accessible from outside the secure isolated environment")
and the long-standing platform note that applications are *strongly discouraged*
from associating specific fingers with specific applications or operations.

**Therefore: no amount of hooking inside SystemUI, and no reasonable hook in
`system_server`, yields pre-authentication finger routing without weakening
biometric verification. This audit recommends against it.**

---

## 4. Device-specific or portable?

| Question | Answer |
|---|---|
| Does AOSP strip the identifier? | Yes, at the same boundaries on Android 10–16. That part is portable. |
| Does One UI 8 use the same callback contract? | **Unverified.** The keyguard classes this project already hooks are Samsung's (`KeyguardSec*`), so the biometric wiring is vendor code. It must be dumped on the device before claiming a signature. |
| Is the HAL's `fid` reliable? | Only per vendor. The HAL contract allows `fid = 0` ("no identity"). Samsung's ultrasonic stack is proprietary, so even a system_server approach would be device- and ROM-specific. |
| Would a future Android release keep it working? | No guarantee: this is hidden API surface that has moved repeatedly (`Fingerprint` → `BiometricPrompt`, `getId()` hidden, identifier nulled). |

So: the *blocker* is portable; any workaround would be device-specific and
fragile.

---

## 5. How to verify on the actual S21 Ultra (read-only)

Nothing below changes the device. It records what the shipped stack does.

```bash
# 1. Sensor and enrollment state (no finger identity is expected here)
adb shell dumpsys fingerprint

# 2. Watch the biometric chain while touching the sensor
adb logcat -b all -s FingerprintService:V BiometricService:V KeyguardUpdateMonitor:V

# 3. Does any per-finger value appear at all?
adb logcat -b all | grep -iE "onAuthenticated|fid="
```

What each outcome means:

- **`onAuthenticated(fid=…, gid=…)` appears in logcat** → the vendor HAL logs the
  identifier from `system_server` (a debug build or verbose HAL). It confirms the
  id exists below the client boundary; it does *not* put it in SystemUI.
- **Only `onFingerprintAuthenticated` / "Biometric authenticated (fingerprint)"**
  → the client boundary behaves exactly as the AOSP sources above.
- **No per-finger value anywhere** → no observable channel at all on this ROM.

`dumpsys fingerprint` on a user build typically reports sensor properties and
enrollment counts, not individual templates — which is the intended behaviour.

---

## 6. Alternatives that would meet the intent (not implemented)

| Option | What it does | Cost / risk |
|---|---|---|
| **A. Keep PIN routing** | Pre-authentication, decides before any verification, wrong entry reveals nothing | Already shipped |
| **B. Profile selector before authentication** | Add a small "Main / Space 2" selector to the lock screen; the user picks a space, then authenticates normally (PIN or biometric) against *that* user | Needs keyguard UI work and a new state machine; keeps the security property because the choice is explicit and verification still happens against the selected user |
| **C. Per-space biometric enrollment** | Android enrolls fingerprints per user, so Space 2's own fingerprints are separate from user 0's. Documenting that gives "different finger, different space" only after an explicit switch | No code change; does not satisfy "one finger press chooses the space" |

Option **B** is the only design that delivers the *intent* of the request
(one gesture chooses the space) while keeping the guarantee that nothing is
verified for the wrong user. It also works with face unlock later, because it
does not depend on biometric identity at all.

---

## 7. Non-goals and hard rules

- No reading of raw fingerprint templates or biometric data.
- No bypass of biometric verification.
- No treating unauthenticated sensor events (finger-down, `onAcquired`) as
  successful authentication.
- No new hook scope (`system_server`) will be added for this; the audit above
  explains why it would not deliver the feature anyway.

**Recommendation: do not implement fingerprint routing. If single-gesture space
selection is desired, build option B.**
