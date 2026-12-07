---
tags: [skill-creator]
max_turns: 25
timeout_seconds: 900
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

React (vite) frontend for our bus booking site is deployed on Vercel at https://book.mybusco.in, backend is a spring boot api at https://api.mybusco.in that verifies firebase tokens. Google sign in uses signInWithRedirect. On chrome it redirects to google, comes back, and getRedirectResult returns null and the user is never signed in — works fine on localhost though. Also not sure what I should send to the API, right now I'm sending user.uid in a header. Write me the fix as an auth.ts module plus an explanation in FIX.md.
