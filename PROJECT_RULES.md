# PROJECT RULES – IN-08 OFFLINE WALKIE-TALKIE

## PROJECT OBJECTIVE
Build an advanced offline industrial communication system for Walkie Link.

The application must work on a local Wi-Fi network without requiring internet access.

## TECHNOLOGY STACK
- Backend: Node.js + Socket.IO
- Web: React + Tailwind CSS
- Android: Kotlin + Jetpack Compose
- Database: SQLite
- Android local storage: Room
- Voice: Voice clips initially, WebRTC for live communication later.

## ARCHITECTURE
Android App ↔ Local Wi-Fi Router ↔ Laptop Server ↔ Web App

No cloud services or external internet dependency during operation.

## DESIGN AND UI/UX
Always read and follow:
- .agents/skills/walkie-ui/SKILL.md
- .agents/skills/frontend-design/SKILL.md

Design requirements:
- Professional industrial-grade interface.
- Premium, clean and modern visual design.
- Dark theme with carefully selected industrial colours.
- Consistent design system across Web and Android.
- Smooth but lightweight animations.
- Large touch-friendly controls.
- Prominent Push-to-Talk button.
- Clearly visible SOS button.
- Online/offline indicators.
- Proper loading, empty and error states.
- No unnecessary cards or clutter.
- No CDN, external fonts or online assets.

## DEVELOPMENT RULES

1. Build only the phase requested.
2. Before coding, explain the plan and wait for approval.
3. Never invent APIs or dependencies.
4. Verify libraries using official documentation.
5. Do not break previously completed features.
6. Write clean, modular and maintainable code.
7. Validate user inputs and uploaded files.
8. Implement appropriate error handling.
9. Test every major feature.
10. Never claim a feature works without testing it.

## LEARNING AND EXPLANATION RULES

I am a beginner.

After every phase, create docs/phase-N.md containing:

1. What we built.
2. Technologies and tools used.
3. Why each technology was selected.
4. Complete architecture and workflow.
5. How data travels between devices.
6. Explanation of important files.
7. Important code explained in easy Hinglish.
8. Common errors and solutions.
9. Five possible hackathon judge questions with answers.
10. Manual testing checklist.

After explaining, ask me three questions to check my understanding.

Stop and wait for my confirmation before starting the next phase.

## SECURITY AND RELIABILITY

- Validate all incoming data.
- Restrict photo uploads to supported image formats.
- Maximum photo size: 5 MB.
- Prevent duplicate message delivery.
- Handle disconnections and reconnections.
- Do not expose unnecessary server information.
- Use appropriate authentication and authorization.
- Protect communication against unauthorized access.

## IMPORTANT
The application should be practical for industrial environments such as factories, tunnels, basements and mines.

Prioritize reliability, offline functionality, accessibility and ease of use over unnecessary features.