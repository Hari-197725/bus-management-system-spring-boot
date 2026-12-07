---
tags: [skill-creator]
max_turns: 25
timeout_seconds: 900
allowed_tools: [Read, Glob, Grep, Skill, Write, Edit, Bash]
---

our spring boot bus booking api uses firebase auth. right now the admin is a single hardcoded uid in application.properties (app.admin.uid) and AdminGuard compares against it. i want multiple admins and to be able to grant/revoke admin without redeploying. rewrite FirebaseAuthFilter and AdminGuard to do this properly with firebase, and add an endpoint (or whatever you recommend) for granting admin. also tell me what the android/web app has to do after someone is made admin. write the updated java files plus a short NOTES.md

Input files: FirebaseAuthFilter.java, AdminGuard.java
