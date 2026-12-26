package com.example.data.local

object TemplateSeeds {
    val builtInTemplates: List<TemplateEntity> = listOf(
        TemplateEntity(
            id = "tpl_daily_journal",
            name = "Daily Journal",
            category = "Personal",
            description = "Morning gratitude, priorities & evening reflection",
            defaultTitle = "Daily Journal",
            contentTemplate = "## Morning Focus\n- Top 3 Priorities:\n  1. \n  2. \n  3. \n\n## Gratitude\n- \n\n## Evening Reflection\n- Wins today:\n- Lessons learned:\n",
            noteType = NoteType.TEXT.name,
            colorHex = "#FFF4DC",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_shopping_list",
            name = "Shopping List",
            category = "Life",
            description = "Groceries & household items checklist",
            defaultTitle = "Shopping List",
            contentTemplate = "Quick groceries & essentials checklist.",
            checklistTemplateJson = "[\"Fresh Vegetables & Fruits\",\"Milk & Dairy\",\"Whole Wheat / Rice\",\"Coffee / Tea\",\"Household Supplies\"]",
            noteType = NoteType.CHECKLIST.name,
            colorHex = "#E4F6F1",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_meeting_notes",
            name = "Meeting Notes",
            category = "Work",
            description = "Attendees, agenda, key decisions & action items",
            defaultTitle = "Meeting Notes",
            contentTemplate = "## Attendees\n- \n\n## Agenda\n- \n\n## Key Decisions\n- \n\n## Next Steps\n- ",
            checklistTemplateJson = "[\"Share meeting summary\",\"Assign follow-up owners\",\"Schedule next check-in\"]",
            noteType = NoteType.TEXT.name,
            colorHex = "#E6F0FA",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_study_notes",
            name = "Study Notes",
            category = "Education",
            description = "Cornell-style key concepts, questions & summary",
            defaultTitle = "Study Notes",
            contentTemplate = "## Topic & Subject\n\n## Key Concepts & Formulas\n- \n\n## Important Questions\n- \n\n## Quick Summary\n",
            noteType = NoteType.TEXT.name,
            colorHex = "#EEEBFF",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_lecture_notes",
            name = "Lecture Notes",
            category = "Education",
            description = "Structured lecture capture with timestamps & doubts",
            defaultTitle = "Lecture Notes",
            contentTemplate = "## Course / Instructor\n\n## Main Points\n1. \n2. \n\n## Doubts to Clarify\n- \n\n## Assignment / Reading\n- ",
            noteType = NoteType.TEXT.name,
            colorHex = "#E6F0FA",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_expense_tracker",
            name = "Expense Tracker",
            category = "Finance",
            description = "Monthly budget, daily expenses & savings summary",
            defaultTitle = "Expense Tracker",
            contentTemplate = "## Monthly Budget\nTarget: ₹0\n\n## Expense Log\n| Date | Item | Category | Amount |\n| --- | --- | --- | --- |\n| Today | Groceries | Food | ₹450 |\n| Today | Commute | Travel | ₹120 |\n\n## Notes\n- ",
            noteType = NoteType.TEXT.name,
            colorHex = "#E4F6F1",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_business_contacts",
            name = "Business Contacts",
            category = "Work",
            description = "Client contact details, company & follow-up notes",
            defaultTitle = "Business Contact",
            contentTemplate = "## Contact Card\n- Name: \n- Company: \n- Role: \n- Phone: \n- Email: \n- Address: \n\n## Meeting Context\n- ",
            noteType = NoteType.TEXT.name,
            colorHex = "#ECEFF3",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_project_plan",
            name = "Project Plan",
            category = "Work",
            description = "Goals, milestones, risks & deliverables",
            defaultTitle = "Project Plan",
            contentTemplate = "## Objective\n\n## Scope & Deliverables\n- \n\n## Milestones\n- Phase 1: \n- Phase 2: \n\n## Risks & Mitigations\n- ",
            checklistTemplateJson = "[\"Define requirements\",\"Finalize timeline\",\"Kickoff review\"]",
            noteType = NoteType.TEXT.name,
            colorHex = "#E6F0FA",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_interview_notes",
            name = "Interview Notes",
            category = "Work",
            description = "Candidate evaluation, questions & strengths",
            defaultTitle = "Interview Notes",
            contentTemplate = "## Candidate / Role\nName: \nPosition: \n\n## Technical & Problem Solving\n- \n\n## Strengths\n- \n\n## Concerns / Follow-up\n- \n\n## Recommendation\n",
            noteType = NoteType.TEXT.name,
            colorHex = "#FFEAE4",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_travel_plan",
            name = "Travel Plan",
            category = "Life",
            description = "Itinerary, bookings, packing list & budget",
            defaultTitle = "Travel Itinerary",
            contentTemplate = "## Destination & Dates\n\n## Flights / Train / Stay\n- \n\n## Day-by-Day Itinerary\n- Day 1: \n- Day 2: \n",
            checklistTemplateJson = "[\"ID / Passport & Tickets\",\"Chargers & Power Bank\",\"Medications\",\"Clothing & Essentials\"]",
            noteType = NoteType.CHECKLIST.name,
            colorHex = "#FFF4DC",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_habit_tracker",
            name = "Habit Tracker",
            category = "Personal",
            description = "Weekly habits & daily consistency tracker",
            defaultTitle = "Habit Tracker",
            contentTemplate = "## Weekly Habit Goals\nTrack daily consistency below:",
            checklistTemplateJson = "[\"Morning Walk / Workout (30m)\",\"Read 20 Pages\",\"Hydration 2.5L\",\"Meditation / Journaling\",\"Zero Junk Sugar\"]",
            noteType = NoteType.CHECKLIST.name,
            colorHex = "#E4F6F1",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_weekly_planner",
            name = "Weekly Planner",
            category = "Productivity",
            description = "Monday through Sunday schedule & top goals",
            defaultTitle = "Weekly Planner",
            contentTemplate = "## Top Weekly Goals\n1. \n2. \n3. \n\n## Schedule\n- Monday: \n- Tuesday: \n- Wednesday: \n- Thursday: \n- Friday: \n- Weekend: ",
            noteType = NoteType.TEXT.name,
            colorHex = "#EEEBFF",
            isBuiltIn = true
        ),
        TemplateEntity(
            id = "tpl_private_journal",
            name = "Private Journal",
            category = "Private",
            description = "Password-protected encrypted personal journal",
            defaultTitle = "Private Journal",
            contentTemplate = "## Private Entry\n\nWrite freely. This note is locked and encrypted on device using Android Keystore.",
            noteType = NoteType.TEXT.name,
            colorHex = "#FCE8F1",
            isBuiltIn = true,
            isPrivate = true
        )
    )
}
