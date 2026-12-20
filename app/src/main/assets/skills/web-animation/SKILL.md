---
name: web-animation
description: "Add smooth, tasteful motion to a web page: entrances, scroll reveals, hover and press feedback, page transitions, animated numbers, scroll-driven scenes with CSS, the Web Animations API or GSAP. Use when the user asks for animations, transitions, motion, scroll effects, parallax or to make a page feel alive."
---

# Web animation

Motion should explain and feel physical, never just decorate. Fast and smooth beats slow and showy.

## Rules

- Animate only `transform` and `opacity` (and `filter` sparingly). Never animate `width`, `height`, `top`, `left` or `box-shadow` on many elements.
- Durations: press/hover 100–150 ms, small UI 150–250 ms, entrances 300–500 ms, big scene moves 600–900 ms.
- Easing: out for things arriving `cubic-bezier(0.2, 0.8, 0.2, 1)`, in-out for things moving across `cubic-bezier(0.65, 0, 0.35, 1)`, never linear except for loops and progress.
- Stagger lists by 30–60 ms, at most ~8 items; the rest appear together.
- Distances small: things rise 8–24 px, not 100.
- Respect `@media (prefers-reduced-motion: reduce)`: turn movement into a quick fade or nothing.
- Nothing loops forever in the reading area. A loop belongs to a loader or a deliberate background.

## Tools, simplest first

1. CSS transitions for hover, focus and press (`transform: scale(.97)` on `:active`).
2. CSS `@keyframes` + `animation` for entrances; `animation-timeline: view()` for scroll reveals where supported, with an `IntersectionObserver` fallback that adds a class.
3. Web Animations API (`el.animate(...)`) for JS-driven one-offs, it needs no library.
4. View Transitions API (`document.startViewTransition`) for page or state changes.
5. GSAP + ScrollTrigger (from `https://cdn.jsdelivr.net/npm/gsap@3.12.5/dist/gsap.min.js` and `.../ScrollTrigger.min.js`) for pinned sections, timelines and scrubbed scroll scenes.

## Recipes

Reveal on scroll:

```css
.reveal { opacity: 0; transform: translateY(16px); transition: opacity .5s cubic-bezier(.2,.8,.2,1), transform .5s cubic-bezier(.2,.8,.2,1); }
.reveal.in { opacity: 1; transform: none; }
@media (prefers-reduced-motion: reduce) { .reveal { transform: none; transition: opacity .2s; } }
```

```js
const io = new IntersectionObserver(es => es.forEach(e => { if (e.isIntersecting) { e.target.classList.add('in'); io.unobserve(e.target); } }), { rootMargin: '0px 0px -10% 0px' });
document.querySelectorAll('.reveal').forEach((el, i) => { el.style.transitionDelay = `${Math.min(i % 8, 7) * 40}ms`; io.observe(el); });
```

Counting number: animate with `requestAnimationFrame` and an ease-out over ~800 ms; format with `Intl.NumberFormat`.

Pinned scroll scene (GSAP): `gsap.timeline({ scrollTrigger: { trigger: '.scene', start: 'top top', end: '+=150%', scrub: 0.5, pin: true } })`.

## Check

- Record or watch it at normal speed on a phone: no jank, no layout jumps, text readable while things move.
- Open the page in the app's preview before telling the user it is done.
