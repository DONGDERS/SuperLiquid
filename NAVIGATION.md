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

Regression tests in `NavigationSelectionHandoffTest` cover delayed confirmation,
timeout, rapid requests, external navigation, duplicate click forwarding and
missing host selection. Run these through the existing CI unit-test task.

QQ Music's mini-player uses `GlassBackdropSurface` behind its existing controls.
The standard surface reuses `LiquidGlassPanel`/`LiquidGlassHostLayout`; the extreme
surface uses Glasmio `GlassSurface`. Bounds come from the native background and
content, and only the page is sampled. The original background remains until
glass has drawn, is suppressed again if restored by the host, and is restored on
failure or detach. The added surface never consumes touches or accessibility.

NetEase Cloud Music 9.6.40 uses the native `bottomNav` cells and forwards clicks
to the host. The shared renderers hide the native dock after the first frame and
give its reserved space back to `mainActivityViewPager`. The mini-player uses a
single shared glass surface behind `miniPlayBarReallyRoot` and keeps the native
controls. Its lift is independent of navigation height and defaults to 20 dp.

QQ Music's portrait video feed uses `QqMusicVideoLayout` independently of
navigation rendering. Its verified `iqx` / `ir8` / `fkb` ancestry is extended to
fill the page and the sibling `bw3` bottom reserve is removed from layout. The `f4n`
control cover keeps its native touch handling; its bottom margin uses the
configured lift directly without automatic clearance. The video surface itself
remains full height. QQ Music settings expose a 0–96 dp video control lift
defaulting to 20 dp. Navigation and player glass use dark mode while the
portrait video page is visible, and follow the host theme otherwise.
The lift is independent of mini-player lift and participates in preference
reload, defaults, backup and restore. Pre-draw reasserts the video layout, which
is restored on leaving the feed, disabling glass, or detaching. Unknown ancestry
and landscape are left to the host.

Both QQ Music rendering modes read `QqMusicNativeSelection`, with the last known
host item, native selected flags, and an initial first-item bootstrap as fallbacks.
The proxy selection must be published before the standard installer's capsule
can draw; treating a drawn background as a complete selection frame hides this
failure. The first-draw timeout now includes renderer, proxy-row and capsule
diagnostics, and both modes report selection and geometry transitions.
