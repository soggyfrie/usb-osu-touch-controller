# How osu! handles touchscreen input (upstream research)

Source: the open-source `ppy/osu` repository (master), primarily
`osu.Game.Rulesets.Osu/UI/OsuTouchInputMapper.cs` (osu!standard) and
`osu.Game.Rulesets.Mania/UI/Column.cs` + `ManiaTouchInputArea.cs`
(osu!mania). The two rulesets are **not** alike — this app follows the
standard mapper's model, because that is the finger-order model required here.

## osu!standard: finger-order touch mapper

`OsuTouchInputMapper` keeps `trackedTouches`: a chronological list of
`TrackedTouch { TouchSource Source; OsuAction? Action; bool DirectTouch; … }`.
`TouchSource` (Touch1, Touch2, …) is the framework's per-contact identity —
the analogue of Android's `pointerId`.

`OnTouchDown` (abridged):

```csharp
OsuAction action = trackedTouches.Any(t => t.Action == OsuAction.LeftButton)
    ? OsuAction.RightButton
    : OsuAction.LeftButton;

// Ignore any taps which trigger an action which is already handled.
// But track them for potential positional input in the future.
bool shouldResultInAction = … && trackedTouches.All(t => t.Action != action);
```

So: first touch with no LeftButton active → **LeftButton**; a touch arriving
while Left is held → **RightButton**; a touch arriving when its would-be
action is already held gets `Action = null` (tracked, no gameplay effect).

`OnTouchUp` releases **only that touch's** action
(`TriggerReleased(tracked.Action)`) and removes it from the list. There is no
promotion: if finger A (Left) lifts while finger B (Right) is held, Right
stays held, and the *next* new touch becomes Left again (because the check
is "is any tracked touch holding LeftButton?", evaluated at down-time).
Tests in `TestSceneOsuTouchInput.cs` cover exactly the streaming/alternation
cases (including a "maximum of three touches" extended scenario with direct
circle touches).

The mapper additionally splits each touch into a *positional* role
(`positionTrackingTouch` — which finger drives the cursor, with
direct-circle-touch and 100 px travel lock-in rules) vs *action* touches.
This app has no cursor, so only the action half is adopted.

### Adopted here

`PointerSlotTracker` is a deliberate miniature of this mapper with Left/Right
replaced by slot 0/1 and `TouchSource` by Android `pointerId`:

- slot = lowest free slot at down-time ("Left if free, else Right");
- tracked-but-unassigned extra fingers (`Action == null` upstream);
- release affects only the lifting finger; no promotion of held fingers;
- a *new* finger after a release reuses the freed slot immediately
  (enables fast alternation, the core osu! touchscreen technique).

## osu!mania: positional columns, refcounted per column

Mania touch is completely different. `Column.OnTouchDown` does
`TriggerPressed(Action)` and increments a per-column `touchActivationCount`;
`OnTouchUp` decrements and releases only at zero. What a touch *does* depends
on **where** it lands: the column under the touch (columns even accept
touches in the gaps next to them, via inflated `ReceivePositionalInputAt`),
or, with the touch-overlay mobile layout, the big `ManiaTouchInputArea`
receptor pads at the bottom. Multiple fingers on the same column merely
refcount it (`TestOneColumnMultipleTouches`).

### Consequence for this app

This controller implements **finger-order**, not position. For osu!mania that
means: bind slot 0/slot 1 to two adjacent column keys (e.g. a 4K map's middle
columns) and play those two columns with alternating fingers regardless of
where they land — exactly how you'd play two keys on a keyboard. It does not
try to emulate mania's positional columns (that would need screen regions,
which the requirements explicitly reject: "touching different areas must not
be necessary").

## Framework level (for completeness)

Below the rulesets, osu!framework's `TouchHandler` turns OS touch contacts
into `Touch` events keyed by `TouchSource`, and `InputManager` can emulate
mouse input from the latest touch (single-pointer assumption) — the ruleset
mappers above exist precisely to fix the limitations of that default for
gameplay. The Android side of this project plays the `TouchHandler` role:
it must preserve per-contact identity (`pointerId`) and down/up transitions,
which is what `TouchSurfaceView`/`PointerSlotTracker` do.
