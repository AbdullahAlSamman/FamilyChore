# QA scenario catalogue

Reusable emulator scenarios for the `verify-android` skill. Reports list IDs with a result (`PROOF-02 PASS`) instead of repeating steps. Add a scenario here when a ticket adds a user flow; give a ticket-only check an ad-hoc ID in the report (`T44-a`) and move it here if it will be repeated.

Format: `ID` title. Mode: S (Single Device), M (Multiple Devices, server on `http://10.0.2.2:8080`), S/M (either). Steps. Expected.

Chore statuses are written here as in the code; the app shows them as text (PENDING "To do", PENDING_APPROVAL "Waiting for review", APPROVED "Approved", REJECTED "Declined", EXCUSED "Excused").

## Smoke set
Run on every pass for the role the ticket touches: `ONB-01` or `ONB-02` (mode under test), `AUTH-01`, `AUTH-02`, `CHORE-01`, `CHORE-02`, `REVIEW-01`.

## Onboarding (ONB)
- `ONB-01` Create family, single device. S. Choose Your Setup, Single Device, Setup New Family, family name + parent nickname, Create Family, parent PIN, Submit. Expected: parent dashboard, Overview shows the parent with 0 pts.
- `ONB-02` Create family on server. M. Multiple Devices, Connect Manually `http://10.0.2.2:8080`, Setup New Family, name + nickname, Create Family, PIN, Submit. Expected: parent dashboard; the family exists on the server.
- `ONB-03` Join family by QR, grant camera. M. Welcome, Join Existing Family. Expected: camera permission asked on entry; after grant the scanner runs.
- `ONB-04` Join family by QR, deny camera. M. As `ONB-03`, Don't allow, then Retry (Refresh icon). Expected: "Camera permission required"; Retry asks again; no request by itself.
- `ONB-05` Join family by a real QR. M. Parent opens Invite Member; save a screenshot of the code and start the emulator with `-camera-back imagefile:<png>` (landscape, code in the middle), then Join Existing Family. Expected: the invited member's dashboard opens (a member with a PIN enters it first). A code that is no invite shows "Invalid QR code" and scanning goes on. A used or expired invite says so and asks for a new QR code.
- `ONB-06` Open invite follows its code. M. Parent opens Invite Member and leaves it open; join with it (second device or curl `/auth/pair/confirm`). Expected: the dialog closes by itself within 3 s and a second join with that code is refused. Open it again and wait 2 minutes: a new code appears by itself, the old one is refused, the new one works. Press Home for over 2 minutes: the server log shows no new code meanwhile; on return a new one appears at once.

## Profile login (AUTH)
- `AUTH-01` Parent PIN login. S/M. Select Profile, parent, enter PIN, Submit. Expected: parent dashboard.
- `AUTH-02` Child login without PIN. S/M. Select Profile, child. Expected: child dashboard, Today tab.
- `AUTH-03` Profile badge. S/M. Create a daily chore for a child, relaunch. Expected: the child's badge counts today's instance only (1), the parent's the chores waiting for approval.
- `AUTH-04` Back during the PIN check. M. Right PIN, then back at once: `adb shell "input tap <Submit> & sleep 0.1; input keyevent 4; wait"`, also with the arrow. Expected: Select Profile; no `token` or `user_id` in `files/datastore/settings.preferences_pb`, no new `SESSION` row in the server's `auth_tokens`.

## Family management (FAM)
- `FAM-01` Add child. S/M. Family tab, Add Member, Child, nickname, Save. Expected: child listed; in M mode the invite QR dialog opens.
- `FAM-02` Member picture by camera, grant. S/M. Family tab, Change Picture, Camera, allow, Take Photo. Expected: the front camera opens; Switch camera changes to the back one and back; photo becomes the avatar.
- `FAM-03` Member picture by camera, deny. S/M. As `FAM-02`, Don't allow. Expected: camera stays closed; picture source dialog stays usable (gallery, presets).
- `FAM-04` Change PIN over a refresh. S/M. Child without PIN requirement, Change PIN, type a PIN; make the dashboard reload (M: stop and start the server; S: unit test), Save. Expected: dialog and typed PIN stay; the PIN switch stays off.

## Chores (CHORE)
- `CHORE-01` Create chore. S/M. Tasks tab, Add Chore, name, points, assignee, Save Chore. Expected: chore listed as PENDING for the assignee.
- `CHORE-04` Invalid chore. S/M. Add Chore, save with no name, then with 0 points. Expected: the form stays open with the error and what was typed; nothing is created.
- `CHORE-05` Two chores in a row. S/M. `CHORE-01` twice. Expected: the second form is empty with 10 points.
- `CHORE-06` Weekly chore. S/M. Weekly on today's weekday, save (S: relaunch). Expected: one instance due today, none on the next day.
- `CHORE-07` Time zone change. S. Daily chore, relaunch; change the device time zone to one with the same calendar day (`adb shell cmd alarm set-timezone America/New_York`), relaunch, log in as the child. Expected: one instance for today, still open; restore the time zone.
- `CHORE-02` Child submits a chore without proof. S/M. Child Today tab, submit the chore. Expected: PENDING_APPROVAL; parent sees it with Approve / Decline.
- `CHORE-03` Picture from another device. M. A second device (or curl with a parent session) uploads a chore picture, then replaces it, while the app is on Tasks. Expected: the picture appears and changes without a refresh; a recurring chore's instances show it too.
- `CHORE-08` Change and remove a preset picture. M. Parent picks another preset for an existing chore, then Remove Image; refresh. Expected: a second client gets both changes; the picture stays changed here after the refresh; a removed picture shows the empty tile.
- `CHORE-09` Monthly chore. S/M. Monthly, assign a child, save (S: relaunch). Expected: one instance due today, none for tomorrow.
- `CHORE-10` Weekly without a day. S/M. Weekly, no day, save; then pick a day and save. Expected: first "Choose at least one day." in the form, then the chore is saved.
- `CHORE-11` Penalty. S/M. Custom with a time window ending in a few minutes, penalty 5; the child submits inside the window, the parent declines after it. Expected: penalty field only with a window; REJECTED, child loses 5 points, History shows the declined chore. The next day, at any time, a decline does the same, also without a due date.
- `CHORE-12` Missed chore. S/M. Two Custom chores with windows ending in a few minutes, five minutes apart, penalty 5, nothing submitted; the parent stays on Tasks without touching anything, then Apply penalty on one, Excuse on the other. Expected: "Not submitted within the time window" and both buttons appear by themselves on each chore, one minute after the shown end time and not before; REJECTED and -5 for the first, EXCUSED and no points for the second; the child sees no Submit on either. Left alone, a missed chore still shows both buttons the next day, before and during that day's window.
- `CHORE-13` No location in an uploaded picture. M. Parent sets a gallery photo with GPS data, best a rotated one, as chore picture. Expected: the file in the server's `data/storage` has no GPS data and the picture is upright on every device.

## Photo proof (PROOF)
- `PROOF-01` Add proof, grant, submit. S/M. Chore with Requires Photo Proof; child Today, Add Proof, allow, Take Photo. Expected: the back camera opens, Switch camera works; the proof is saved (S: on the device, M: on the server); chore PENDING_APPROVAL; "Previous proofs" shown.
- `PROOF-02` Add proof, deny. S/M. Child Add Proof, Don't allow. Expected: camera stays closed; no dialog after tab switch or Settings round trip.
- `PROOF-03` Add proof again after deny. S/M. After `PROOF-02`, tap Add Proof again (clear `USER_FIXED` first if Android set it). Expected: permission asked again.
- `PROOF-04` Parent views proof. S/M. Parent Tasks, View Proof. Expected: Photo Proof Verification dialog with the child's photo and submission count.
- `PROOF-05` Declined proof, new photo. S/M. After `PROOF-04`, Decline; the child adds a new photo; parent opens View Proof and approves. Expected: child sees "Previous proofs" and Add Proof again; the viewer pages through both photos with their outcomes; points are added once.
- `PROOF-06` Failed proof upload. M. Child opens the camera; make the upload fail (proxy answering 500 on `/proof`), take the photo; then let it pass and add a proof again. Expected: message to tap Add Proof again, chore still PENDING; the second photo is submitted.
- `PROOF-07` Photo too large. M. As `PROOF-06`, with the proxy answering 413. Expected: "The photo is too large to send...", chore still PENDING. The server itself: a direct upload of 40 MB to `/proof` gets 413, not a hang.
- `PROOF-08` Switch camera right after the shutter. S/M. Tap Take Photo and Switch camera within a few milliseconds (two `input tap` in one `adb shell`). Expected: the photo is kept; the button is dimmed meanwhile.

## Review (REVIEW)
- `REVIEW-01` Approve. S/M. Parent approves a PENDING_APPROVAL chore. Expected: APPROVED; child points increase; History shows the transaction.
- `REVIEW-02` Decline. S/M. Parent declines. Expected: back to PENDING until the window has ended on the due day, REJECTED after it; penalty applied when set.
- `REVIEW-03` Live points. M. Child dashboard open on this device; a parent on a second client approves a chore and gives behavior points. Expected: points and History change at once, without a refresh.

## Behavior (BEHAV)
- `BEHAV-01` Give behavior points. S/M. Behavior tab, tap a card, type a note, Give. Expected: nothing is saved before Give; message "-10 for <child>"; the entry shows name, note, parent and time; the child sees it on Today and in History.
- `BEHAV-02` Choose the child. S/M. Family with two children, relaunch, open Behavior. Expected: no child chosen, "Choose a child first.", cards do nothing; with one child it is chosen; the Add Chore assignee does not change it.
- `BEHAV-03` Made up for it. S/M. On a behavior deduction tap Made up for it, Give back. Expected: a second entry "Made up for: <name>" with the full points; the deduction says "Points given back" and has no button; chore penalties have none.
- `BEHAV-04` Manage behaviors. S/M. Manage: add with the name `Lie2`, then `Lies`, Bad; change only the points of a default; remove one. Expected: "Use only letters and spaces."; list changes at once and after a relaunch; the default keeps its translated name; History is unchanged.
- `BEHAV-05` Empty list. S/M. Remove all behaviors, relaunch. Expected: "No behaviors yet. Add the first one." with Add behavior; the defaults do not come back.
- `BEHAV-06` List from another device. M. A second parent session (curl) posts a behavior while the app is on Behavior. Expected: it appears without a refresh; a child session gets 403.
- `BEHAV-07` Paused while disconnected. M. Open the give dialog, stop the server. Expected: Give, cards, Made up for it, Add, Edit and Remove are disabled; Cancel works; all back after the restart, nothing saved.
- `BEHAV-08` Two parents edit one behavior. M. Open the edit form, rename the behavior in a second parent session (curl), change the points, save twice. Expected: first save "Another parent changed this behavior to ..." with the new name in the form and the typed points kept; second save stores both.
- `BEHAV-09` List that cannot be loaded. M. First sign-in on a cleared app while `GET .../behaviors` fails. Expected: "The behaviors could not be loaded." with Try again, no Add behavior, also in Manage; after the server answers again, Try again shows the list.
- `BEHAV-10` Chore named like a behavior. S/M. Add Chore with the name `helping others`. Expected: "This is the name of a behavior. ...", the form stays open, nothing is created.

## Reward Store (REWARD)
- `REWARD-01` Manage rewards. S/M. Rewards tab, Add reward: save empty, then name, price and picture; edit the price; remove. Expected: "Enter a name." first; the list changes at once; the child's Store shows the same.
- `REWARD-02` Ask and take back. S/M. Child with points, Store: Ask, then Take back. Expected: the balance stays, "Available for rewards" drops by the price and comes back; a reward that is too expensive says how many points are missing and Ask is disabled; History is unchanged.
- `REWARD-03` Approve at the price of the request. S/M. After the child asked: change the price, remove the reward, take points until too few are left, give some back, Approve. Expected: with too few points Approve is disabled and the missing points show; then one entry "Reward: <name>" with the old price; the child sees Approved.
- `REWARD-04` Two devices decide. M. Approve in the app and with a second parent session (curl) at the same time. Expected: one `REDEMPTION` row; the request leaves both lists.
- `REWARD-05` Live updates. M. Parent on Rewards, child asks with `curl`; child on Store, parent declines with `curl`. Expected: both show within seconds without a refresh; the sibling's `GET .../rewards` has no requests.
- `REWARD-06` Two parents edit one reward. M. As `BEHAV-08` on a reward. Expected: "Another parent changed this reward to ...", typed values kept, the second save stores.
- `REWARD-07` Paused while disconnected. M. Child on Store, stop the server; remove a reward with `curl` right after the restart. Expected: Ask and Take back are disabled; after the reconnect the reward is gone without a refresh.
- `REWARD-08` Outdated approval. M. With a request open on the parent's screen insert a penalty into the server's database, Approve. Expected: "Not enough points for this reward.", the request stays open, the new balance shows.

## Navigation and lifecycle (NAV)
- `NAV-01` Tab switch re-entry. S/M. Switch tabs and back during or after the flow under test. Expected: no dialog or action repeats by itself; state kept.
- `NAV-02` Settings round trip. S/M. Settings, Back. Expected: same as `NAV-01`.
- `NAV-03` Relaunch. S/M. Force-stop and start the app. Expected: Select Profile with cached members; no crash.

## Connectivity (CONN)
- `CONN-01` Server down and back. M. Stop the server while on the dashboard, then restart it. Expected: "Server disconnected" banner, changes blocked with a message; after restart the banner clears and data re-syncs.
- `CONN-02` Offline start of Select Profile. M. Stop the server, relaunch the app, add a member on the server side after restarting it. Expected: saved members and the banner; after the restart the banner clears and the new member appears without Refresh.
- `CONN-03` Background sync after pairing. M. Clear app data, create a family. Expected: `adb shell dumpsys jobscheduler` lists a job for the app without a relaunch.
- `CONN-04` Server at a new address. M. Pair through a TCP forwarder on another host port (`http://10.0.2.2:9090` to 8080), so the forwarder is the old address and the computer's network address the new one; then stop the forwarder and add a member with `curl`. Expected: the banner, then within about 20 s log `Paired server ... found at`, "Back online" and the new member. Also from a relaunch on Select Profile.
- `CONN-05` Another server at the address. M. Dashboard open; stop the server and start one from an empty folder on the same port. Expected: the banner stays, log `Not the paired server`, only `GET /` in that server's log; with the right server back the banner clears. A relaunch while the other server is there unpairs the device (known limit, `core` README).
- `CONN-06` Sign in while the server is down. M. Sign in once with the server, log out, stop the server, relaunch; a wrong PIN, then the right one. Expected: "Invalid PIN", then the dashboard with saved data and the banner; changes disabled, also Change PIN. A child without a PIN enters without one.
- `CONN-07` Lock while the server is down. M. As `CONN-06`, five wrong PINs, then the right one, also after a relaunch. Expected: "Too many wrong PINs" for 5 minutes; a sign-in with the server ends it, also right after it is back.
- `CONN-08` Never signed in here. M. Server down, pick a member who never signed in on this device. Expected: "The server is disconnected. Connect to it once to sign in on this device."
- `CONN-09` Server back during a view-only sign-in. M. As `CONN-06`, then start the server. Expected: the banner clears without a new PIN, data syncs, changes work.
- `CONN-10` PIN changed meanwhile. M. Signed in view only; change that member's PIN in the stopped test server's `pins` table (SHA-256, hex), then start it. Expected: Select Profile with "The server is back. Please sign in again."; with the server down again the old PIN is refused with the text of `CONN-08`.
- `CONN-11` Sign in while another server has the address. M. Select Profile open with the banner, start a server from an empty folder on the same port, pick a member. Expected: view-only dashboard; that server's log has no `/auth/pin/verify` and no `/auth/session` request. The member list is still asked for with the device token, and refused. Also with the PIN typed before the swap, within 30 s of the last health check: log `Not the paired server` before the sign-in.
- `CONN-12` App ended by the system during a view-only sign-in. M. As `CONN-06`, HOME, `adb shell am kill org.aals.family.chore`, open the app, then start the server. Also with something on the port that accepts connections and never answers. Expected: the view-only dashboard with the banner again; with the server back, Select Profile with "The server is back. Please sign in again."

## Pending sync (SYNC)
Trigger a change the app cannot deliver without the outage being noticed first: freeze the server you started with `kill -STOP <pid>` (TCP stays open, requests time out), act, wait ~15s for the timeout, then `kill -CONT <pid>`. Stopping the server is detected at once (the socket closes) and pauses changes instead; `adb reverse --remove` does not cut connections that are already open, so requests still reach the server. Check the server with `curl` (`/family/<familyId>/chores`, `/<familyId>/transactions`, `/auth/family/<familyId>/users`).
- `SYNC-01` Queued chore create. M. Freeze, parent creates a chore, wait, resume. Expected: chore listed at once; log `Queued chore ... not sent yet`; after resume the server has it exactly once.
- `SYNC-02` Queued status change and bonus. M. Freeze, child submits (or parent approves), wait, resume. Expected: local status at once; after resume the server has the status and, for approve, one bonus transaction; points counted once.
- `SYNC-03` Queue survives relaunch. M. Freeze, give behavior points (`BEHAV-01`), wait, force-stop the app, resume, relaunch and log in. Expected: log `Sending 1 queued transaction(s)` on load; server has it once.
- `SYNC-04` Refused queued change. M. Freeze, create a chore, wait, `kill -9` the server (drops the buffered request), restart it, `curl` POST a chore with the same id into another family (id from logcat), then log in. Expected: snackbar "The server refused the task ..."; the chore is gone from the list.
- `SYNC-05` Missed while disconnected. M. Dashboard open (child: approve a chore; parent, Family tab: add a member); stop the server, start it again and make that change with `curl` before the app is back. Expected: it shows within seconds of "Back online" without Refresh.
- `SYNC-06` Member added elsewhere. M. Parent dashboard open on Family; add a child with `curl` (parent session), then change its PIN setting. Expected: the child appears and the PIN switch follows, no Refresh, points unchanged.
- `SYNC-07` Server's clock decides. M. Start the server in another time zone (`JAVA_TOOL_OPTIONS=-Duser.timezone=<zone>`) in which a chore's window is over while it is open on the device. The chore must be created before that window ended in the server's zone, else it gets the next day's window. Child submits, without and with photo. Expected: "Not submitted: ..." and the chore stays open. Parent declines a chore submitted earlier: it ends as rejected with its penalty once.

## Localization (L10N)
- `L10N-01` Arabic on touched screens. S/M. EN/AR button or Settings, switch to Arabic, open the screens the ticket changed. Expected: RTL layout, Arabic strings, no raw English or enum names, nothing clipped.
