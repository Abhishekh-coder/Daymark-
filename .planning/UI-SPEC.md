# Daymark UI-SPEC — Modern, Realistic Android Design Contract

## 1. Visual Philosophy
- **Calm Utilitarian Craft:** Replace template lavender-tinted surfaces, marketing badges, and box-inside-box borders with warm neutral canvases, crisp elevated cards, hairline dividers, and restrained cobalt/monochrome accents.
- **Typography:** Keep locally bundled `Manrope` (headings/titles), `Source Sans 3` (task titles/body/forms), and `Fira Code` (times/countdowns/metrics).
- **Touch & Edge-to-Edge:** Minimum `48.dp` touch targets (`DaymarkSizes.TouchTargetMin`), `enableEdgeToEdge()`, and clean `WindowInsets` handling.

## 2. Surface & Color Hierarchy
- **Light Mode:** Canvas `#FAF9F6`, Cards `#FFFFFF`, Subtle Containers `#F3F2EE` / `#ECEAE4`, Hairline `#E4E2DA`, Primary `#1D4ED8`.
- **Dark Mode:** Canvas `#0F1115`, Low `#161920`, Container `#1C2029`, High `#232834`, Hairline `#2C313F`, Primary `#93B4FF`.
- **Monochrome Mode:** Pure `#FAFAFA` / `#FFFFFF` / `#111111` high-contrast grayscale.

## 3. Component Contracts
- **Headers (`DaymarkHeader.kt`):** Main Dashboard header displays `"Today"` + date subtitle + `ProfileAvatar` (no logo box or `"Local"` pill). Sub-screen headers use `48.dp` back touch target + `titleLarge`.
- **Task Rows (`TaskCards.kt`):** Clean row hierarchy—checkbox, task title, single quiet metadata line (due time / countdown / recurrence), subtle left priority accent, swipe-to-complete / swipe-to-reschedule gestures.
- **Task Capture (`AddTaskScreen.kt` & `EditTaskScreen.kt`):** Single-screen progressive-disclosure composer with inline chips for Date, Time Block (preserving Start->End chaining), Priority, Recurrence, and Reminder, plus Bulk Add toggle.
