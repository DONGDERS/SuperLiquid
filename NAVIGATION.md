# Native navigation integration

Both shared navigation renderers use `NavigationSelectionHandoff`: release settles
directly on the gesture target, and the visual selection stays there while the
host still reports the previous item. Confirmation transfers control back to the
host without restarting the animation. Earlier acknowledgements during rapid
requests are ignored; unrelated host navigation takes precedence. The 1800 ms
deadline is a failure fallback, not an unconditional selection-reset timer.

New adapters should use `GlasmioNavigationInstaller` or the standard tab installer
and controller, forward the native click once, and continue publishing the actual
host selection. Do not first move the capsule back to the old selected index or
schedule a short delayed reset. Keep stable item keys across tab reordering and
reset handoff state when replacing the tab hierarchy. Android proxy views that
draw their own selected artwork can reuse the same handoff policy, as QQ Music
does, without mutating the native host's selected flags.

Treat native visibility and page clearance independently. By default, replacing
the dock should preserve the host's existing layout and hide only native visuals
and hit targets. Do not add a second reserve on top of native insets. If an
adapter's native reserve creates a blank strip, reclaim it only for the affected
page, after verifying the content and dock bounds. Keep that exception when
migrating an existing adapter; recheck it on tab switches and renderer fallback.

Regression tests in `NavigationSelectionHandoffTest` cover delayed confirmation,
timeout, rapid requests, external navigation, duplicate click forwarding and
missing host selection. Run these through the existing CI unit-test task.

X 12.49.0-prod.01 (312490001) uses one Compose view for the feed and five-tab
dock. For the 56 dp dock, the adapter targets only the native dock's visibility
and animated bottom offset, leaving the feed in place. On Grok, it preserves
the host's animated offset and adds only the clearance missing between the
tagged input group and the glass. It removes that extra clearance while the
keyboard or drawer is open, or when glass is not presented. It
warms up the glass dock without presenting it or accepting input. Extreme mode
uses the navigation draw signal, not the background-only surface signal. The
glass dock is presented and made clickable only after native suppression is
confirmed; pages reclaiming the offset also wait for it to reach zero. The
separate 80 dp dock still uses its native hidden branch. Both renderers reuse
native resources, badge counts, selection and click callbacks. The landing
selection is also read when the compact layout is skipped. The host drawer
state temporarily hides the glass and disables its input without remounting it.
A 250 ms guard distinguishes unconfirmed initial
suppression from subsequent restoration and reissues a pending request without
briefly asking Compose to restore the native dock. When scrolling hides the
native dock, the glass dock stays presented and clickable. It collapses only
in extreme mode when the host's scroll-collapse preference is enabled.
A transient focus loss releases native suppression without discarding
the warmed renderer; focus return immediately schedules a new handoff. Pausing
the activity still removes the binding. In `LiquidGlass` logcat, `X dock`
messages share a binding/mount ID and monotonic elapsed time. Confirmation and
fallback include retry counts, host calls, suppression attempts and the last
native offset, so a skipped host recomposition can be distinguished from an
offset that has not settled. Uploads and unrecognized layouts keep
their native controls. The floating publish button is tracked at its native
Compose bounds, including the current scoped FAB path. The glass layer observes
touches starting inside those bounds for press, drag and spring-back feedback.
It does not consume or replay events: Compose still owns the tap, gesture
cancellation and accessibility action. Verify the dock and publish action on-device.

Scroll collapse defaults off and is available only for dual-glass hosts in
extreme mode. X and YouTube reuse their host-specific scroll signals. Other
dual-glass hosts observe vertical gestures starting over scrollable page content
without consuming input. Global appearance, color and scroll-collapse settings
are applied independently.

QQ Music's mini-player uses `GlassBackdropSurface` behind its existing controls.
The standard surface reuses `LiquidGlassPanel`/`LiquidGlassHostLayout`; the extreme
surface uses Glasmio `GlassSurface`. Bounds come from the native background and
content, and only the page is sampled. The original background remains until
glass has drawn, is suppressed again if restored by the host, and is restored on
failure or detach. The added surface never consumes touches or accessibility.

Bottom controls that previously used fixed lift preferences now read the active
Tab glass surface's top edge in window coordinates, excluding shadow and gesture
outsets. Kugou, NetEase and QQ Music mini-players, Railway's home notice and QQ
Music's video controls lift by the measured overlap plus the configured
non-negative extra lift (default 0 dp). The module removes its own lift when the
glass is absent or the keyboard takes over; host layout and any existing
clearance are not counted twice. X Grok uses the same rule for its input.
Measure overlap and empty space on-device for both render modes.

Kugou 20.9.2 anchors a fixed 45 dp mini-player glass to the lower edge of
`PlayingBarMenu`, above the native lower underlay and behind the controls.
Both native lower background layers are suppressed after the first glass draw;
the upper strip and player controls remain native.

NetEase Cloud Music 9.6.40 keeps native `bottomNav` label sizes and forwards
clicks to the host. The shared renderers hide the native dock after the first
frame and give its reserved space back to `mainActivityViewPager`. Each resumed
window discovers its visible native mini-player independently of the dock,
including the separate `MainProcessRNActivity` opened by the search field.
It replaces only the background and keeps the controls; a window without a glass
dock gets no extra lift. Both surfaces follow the host resource router's theme and use
Glasmio's local luminance adaptation when the Quick Listen page is visible.

QQ Music's portrait video feed uses `QqMusicVideoLayout` independently of
navigation rendering. Its verified `iqx` / `ir8` / `fkb` ancestry, including the
outer `main_desk_fragment_pager`, fills the page and the sibling `bw3` bottom
reserve is removed from layout. The `f4n`
control cover keeps its native touch handling; its bottom margin clears the
visible glass dock while the video surface itself remains full height.
Navigation and player glass use dark mode while the
portrait video page is visible, and follow the host theme otherwise.
Pre-draw reasserts the video layout, which
is restored on leaving the feed, disabling glass, or detaching. Unknown ancestry
and landscape are left to the host.

Both QQ Music rendering modes read `QqMusicNativeSelection`, with the last known
host item, native selected flags, and an initial first-item bootstrap as fallbacks.
The proxy selection must be published before the standard installer's capsule
can draw; treating a drawn background as a complete selection frame hides this
failure. The first-draw timeout now includes renderer, proxy-row and capsule
diagnostics, and both modes report selection and geometry transitions.
