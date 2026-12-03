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

QQ Music's portrait video feed uses `QqMusicVideoLayout` after the navigation's
first successful draw. Its verified `iqx` / `ir8` ancestry is extended to fill the
page and the sibling `bw3` bottom reserve is hidden. The `f4n` control cover keeps
its native layout and touch handling, with its bottom margin adjusted to clear
the actual navigation top. The video surface itself remains full height. QQ
Music settings expose an additional 0–96 dp video control lift; zero keeps
automatic navigation clearance. This setting is independent of mini-player lift
and participates in preference reload, defaults, backup and restore. Adaptation
is reasserted on pre-draw and reversed when leaving the feed, disabling glass,
changing rendering mode, or detaching. Unknown ancestry and landscape are left
to the host.

Both QQ Music rendering modes read `QqMusicNativeSelection`, with the last known
host item, native selected flags, and an initial first-item bootstrap as fallbacks.
The proxy selection must be published before the standard installer's capsule
can draw; treating a drawn background as a complete selection frame hides this
failure. The first-draw timeout now includes renderer, proxy-row and capsule
diagnostics, and both modes report selection and geometry transitions.
