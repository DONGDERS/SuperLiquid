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
