---
name: website
description: "Design and build a modern, good-looking website or landing page in plain HTML, CSS and JavaScript: layout, type, colour, responsive design and polish. Use when the user asks for a website, a landing page, a portfolio, a page for a product or event, or to make an existing page look better."
---

# Website

The goal is a page that looks designed, not generated. Decide the look before writing code.

## 1. Decide first (say it in two or three lines)

- Who is it for and the one thing a visitor should do.
- One mood in words (e.g. "calm paper and ink", "loud club poster", "precise technical").
- Type: one display face and one text face at most (Google Fonts or system). Pair by contrast, e.g. a grotesk for headings with a humanist sans for text.
- Colour: a background, a text colour, ONE accent. Check contrast (text ≥ 4.5:1).

## 2. Build

- Files: `index.html`, `style.css`, `main.js` (only if needed), `assets/`. Semantic HTML: `header`, `main`, `section`, `footer`, real `button` and `a`.
- Mobile first. Layout with CSS grid and flex; widths with `min()`, `clamp()` and `max-width: 72ch` for text.
- Fluid type: `font-size: clamp(2.2rem, 6vw + 1rem, 5.5rem)` for the hero, a modular scale (×1.25) for the rest. Tight letter-spacing on big headings (`-0.02em`), normal on text, line-height 1.1 for headings and 1.6 for text.
- Spacing on a 4/8 px scale; generous white space between sections (`padding-block: clamp(4rem, 10vw, 9rem)`).
- Images: real ones the user gave, or none. `width`/`height` set, `loading="lazy"` below the fold, `object-fit: cover`.
- Dark mode with `prefers-color-scheme` and CSS custom properties for every colour.
- Every interactive thing has hover, focus-visible and active states.

## 3. Avoid (these make a page look generated)

- A tiny label above a big headline above a summary line, repeated in every section.
- Purple-to-blue gradients, glows, glassmorphism blur on everything, emoji as icons.
- Three identical cards with an icon in a circle as the main content.
- Centered text everywhere; long paragraphs centered.
- Fake numbers, fake testimonials, lorem ipsum left in.

## 4. Finish

- Check at 360 px, 768 px and 1280 px: nothing overflows horizontally, tap targets ≥ 44 px.
- Title, meta description, favicon, `lang` attribute, alt texts.
- Open it in the app's preview, look at it, fix what looks off, then tell the user where it is.
- For motion use the `web-animation` skill; for WebGL/3D use `3d-website`.
