# -*- coding: utf-8 -*-
"""Full regression part C: Settings/Credits/Feedback, Admin, Mobile, Security, Regression checklist."""
from tc import tc

F, N, R, UI, SEC, P = "Functional", "Negative", "Regression", "UI", "Security", "Performance"
U = "Signed in as User A (regular, verified)"
OWN = U + " | User A owns the test recipe"
ADM = "Signed in as Admin"
M = "Phone width (<= 640px) or real phone | " + U

# ------------------------------------------------------------------ SETTINGS, CREDITS, FEEDBACK
SET = [
    tc("Account", "Account details read-only", "Open Settings", "Name and email shown, not editable", pri="P1"),
    tc("Credits", "Credit balance and held amount", "Start an AI job | open Settings credits block", "Available balance and amount held by running requests shown"),
    tc("AI quality", "Pick level per capability", "Choose Text / Images / Narration levels | reload", "Saved; default marked; unavailable levels disabled", pri="P1"),
    tc("AI quality", "Text and narration LOW only", "Open AI quality", "Text and Narration offer LOW only; Images offer Low/Medium/High", typ=R),
    tc("AI quality", "Fallback note", "Admin disables chosen level's models | open Settings", "Note that a lower level is used"),
    tc("AI quality", "Regular user cannot pin a model", "Check UI as regular user | try saving a model via API", "No model pin option | API returns 403", typ=SEC),
    tc("Diet & health", "Save profile", "Diet, allergies, conditions, goals, calories, notes | Save | reload", "All values persist", pri="P1"),
    tc("Diet & health", "Save/Cancel enabled only on change", "Open section without changes | change a field | Cancel", "Buttons disabled until change | Cancel reverts"),
    tc("Diet & health", "Custom chip max 60 chars", "Add a custom allergy of 70 chars", "Limited to 60", typ=N),
    tc("Diet & health", "Calories range 800-6000 step 50", "Enter 700, 6100, 2025", "Out-of-range and non-step values rejected/adjusted", typ=N),
    tc("Diet & health", "Notes max 500", "Paste 520 chars", "Limited to 500", typ=N, pri="P3"),
    tc("Diet & health", "Use in AI chat toggle", "Turn off 'Use in AI chat' | ask assistant", "Profile not applied to replies"),
    tc("Privacy", "Analytics toggles", "Toggle analytics and replay | reload", "Choices saved; replay needs analytics"),
    tc("Privacy", "Download my usage data", "Click 'Download my usage data'", "File downloads with own events only", typ=SEC),
    tc("Privacy", "Delete my usage data", "Click 'Delete my usage data' > confirm | download again", "Data erased; new download empty", typ=SEC),
    tc("Feedback", "Send feedback all types", "Send Bug, Idea, Complaint, Other", "Each saved with correct type", pri="P1"),
    tc("Feedback", "Title and details required", "Submit with empty title / details", "Validation errors; not sent", typ=N),
    tc("Feedback", "Title 120 / details 4000 limits", "Paste longer text", "Limited to 120 / 4000", typ=N),
    tc("Feedback", "Screenshot types and size", "Attach PNG, JPEG, WebP (<2 MB) | then GIF | then 3 MB PNG", "First three accepted | GIF and 3 MB rejected", typ=N, pri="P1"),
    tc("Feedback", "Renamed file rejected", "Rename a .txt to .png and attach", "Rejected (type checked from file content)", typ=SEC),
    tc("Feedback", "Paste screenshot from clipboard", "Copy an image | paste into dialog", "Screenshot attached", plat="Web"),
    tc("Feedback", "Info we'll attach", "Open the 'Info we'll attach' disclosure", "Shows the context that will be sent"),
    tc("Feedback", "10 reports per hour limit", "Send 11 reports within an hour", "11th refused with clear message", typ=SEC, pri="P3"),
    tc("Feedback", "My reports list", "Open Help & feedback", "Own reports newest first with status and admin reply"),
    tc("Buy credits", "Credit packs shown", "Open /kitchen/credits", "Starter 100/₹99, Standard 500/₹449, Pro 1200/₹999 (Max hidden)", pri="P1"),
    tc("Buy credits", "Purchase in Razorpay test mode", "Buy Starter | pay with Razorpay test card", "'Confirming your payment...' then balance +100 | purchase in history", pri="P1", pre=U + " | Razorpay TEST keys configured"),
    tc("Buy credits", "Cancel / failed payment", "Open Razorpay and close it or use a failing test card", "No credits added; clear message", typ=N, pre=U + " | Razorpay TEST keys configured"),
    tc("Buy credits", "Billing disabled", "Run without Razorpay keys", "'Buying credits isn't available right now'; rest of app works", typ=N),
    tc("Buy credits", "Open order limit", "Start 6 purchases within an hour without paying", "6th refused (max 5 open orders per hour)", typ=SEC, pri="P3"),
    tc("Buy credits", "Negative balance note", "User with negative balance (after refund) opens page", "Note explaining negative balance; AI spending blocked", typ=N, pri="P3"),
    tc("Buy credits", "Purchase history empty", "New user opens page", "'No purchases yet'", pri="P3"),
    tc("Signup grant", "New account gets 50 credits", "Sign up a new user | open credits", "Balance 50", typ=R),
]

# ------------------------------------------------------------------ ADMIN
ADMIN = [
    tc("Access", "Regular user blocked from admin UI", "As User A open /kitchen/admin and sub-pages", "Redirected to /kitchen", typ=SEC, pre=U, pri="P1"),
    tc("Access", "Admin opens admin area", "Open /kitchen/admin", "AI Analytics opens by default", pri="P1"),
    tc("Access", "Admin from allowlist email", "Add a verified user's email to VK_ADMIN_EMAILS | user logs out and in", "User becomes Admin", pre="Server access to config"),
    tc("Access", "Admin on phone", "Open Me sheet as admin on phone", "Admin item shows 'Best on a computer'", typ=UI, plat="Mobile"),
    tc("Analytics", "Date ranges", "Pick 24h, 7d, 30d, 90d, All time, Custom", "Requests list updates for each range", plat="Web"),
    tc("Analytics", "Filters and reset", "Filter by Operation, Model, Status, User | Reset filters", "List filters; reset clears all", plat="Web", pri="P1"),
    tc("Analytics", "Columns and sorting", "Hide/show columns | sort by cost, latency", "Columns toggle; sort works", plat="Web"),
    tc("Analytics", "Paging 25/50/100", "Change page size | Next / Previous", "Correct rows per page", plat="Web"),
    tc("Analytics", "View result / error / details", "Click View result, View error, Details | Show prompt | Copy", "Panels show data; copy works; attempts selectable", plat="Web"),
    tc("Evaluation", "Score an image set", "AI Evaluation > Image sets > open set | rate images 1-5 | defect tags | note | Save", "Scores saved; 'Next unscored set →' moves on", plat="Web"),
    tc("Evaluation", "Note max 2000", "Paste 2100 chars into a note", "Limited to 2000", typ=N, plat="Web", pri="P3"),
    tc("Evaluation", "Compare models", "Open Compare models tab with filters", "Comparison shown", plat="Web", pri="P3"),
    tc("Feedback inbox", "Filter by status and type", "Use status chips and type filter | page through", "Correct reports listed", pri="P1"),
    tc("Feedback inbox", "Report detail and reply", "Open report | view screenshot | change status | reply (max 2000) | Save", "Saved; user sees status and reply", pri="P1"),
    tc("Feedback inbox", "Recipe link in report", "Report sent from Recipe Tool ⋯ > Report a problem", "Report links to the recipe"),
    tc("Config", "Save & apply / Discard", "Change a toggle | Discard | change again | Save & apply", "Discard reverts; save applies immediately", plat="Web"),
    tc("Config", "Reset to defaults", "Reset to defaults > confirm", "Section returns to defaults", plat="Web"),
    tc("Config", "Secrets are masked", "Open keys section", "Saved secrets not shown in plain text", typ=SEC, plat="Web"),
    tc("Credits", "Grant credits", "Grant +10..+500 and −10..−100 to User A", "Balance changes accordingly; ledger entry created", plat="Web", pri="P1"),
    tc("Quality levels", "Edit a quality level", "Change credits (1-20), active model, fallback order | save", "Saved; invalid combos (no model, disabled active model) rejected", plat="Web"),
    tc("Quality levels", "Default level per capability", "Change default Images level", "New users / unset users use it", plat="Web"),
    tc("Quality levels", "Narration steps per charge", "Set 0-20 | try 21", "21 rejected | 0 means one charge per recipe", typ=N, plat="Web"),
    tc("Models", "Add a model", "Add model: capability, provider, model id, key, name, credits | save", "Model listed and usable in levels", plat="Web"),
    tc("Models", "Model key rules", "Key 'A', 'Bad Key!', 49 chars, valid 'my-model-2'", "Only lowercase/digits/dash 2-48 accepted; key not editable later", typ=N, plat="Web"),
    tc("Models", "Prices and credits validation", "Negative USD price | paid model with 0 credits", "Rejected", typ=N, plat="Web"),
    tc("Models", "Delete a model used by a level", "Delete an admin-added model that is a level's active model > confirm", "Next fallback takes over; users who chose it fall back", typ=R, plat="Web"),
    tc("Models", "Cannot delete default model", "Try deleting the configured default model", "Refused; nothing removed", typ=N, plat="Web"),
]

# ------------------------------------------------------------------ MOBILE
MOB = [
    tc("Breakpoints", "Phone layout at <= 640px", "Resize to 375px / use a phone", "Bottom tab bar shown, top links hidden", typ=UI, pri="P1"),
    tc("Breakpoints", "Phone landscape", "Rotate phone (height <= 500px)", "Still phone layout; editor not offered", typ=UI),
    tc("Breakpoints", "Tablet 641-1024px", "Open at 800px", "Desktop layout with tablet tweaks; editor available", typ=UI),
    tc("Tabs", "Bottom tabs navigate", "Tap Home, Recipes, Kitchen", "/kitchen, /kitchen/recipes, /kitchen/hub open; active tab highlighted", pri="P1"),
    tc("Tabs", "Create tab", "Tap raised Create", "Create dialog as bottom sheet", pri="P1"),
    tc("Tabs", "Tab bar hidden in full-screen flows", "Open a recipe and a recipe order", "No tab bar", typ=UI),
    tc("Me sheet", "Me sheet items", "Tap Me", "Account settings, AI credits, theme, Send feedback, Log out (Admin for admins)", pri="P1"),
    tc("Hub", "Kitchen hub", "Open Kitchen tab", "Ingredients, Equipment (counts), Shop, Cart (count/Empty), Orders rows work"),
    tc("Cart", "Cart bottom sheet", "Open cart", "Bottom sheet; total and payment button stay visible; floating button above tab bar", typ=UI),
    tc("Editor", "Editor not supported notice", "Open /tool/editor", "'Recipe editing isn't available on phones'; editor links hidden", pri="P1"),
    tc("Create", "New recipe opens Process view", "Create with AI on phone", "Opens Recipe Process view (not editor) and AI starts right away"),
    tc("AI", "Phone AI creation flow", "Create with AI | leave page | return | approve on approval card", "Status bar progresses; draft as step list; approval with quality level + keep/replace images", pri="P1"),
    tc("AI", "Job pill opens Process view", "Tap AI job pill", "Opens Process view of that recipe"),
    tc("AI", "Quality picker shows Unavailable", "Open run model picker", "'Unavailable' written on disabled buttons (no tooltip needed)", typ=UI),
    tc("Step list", "Open step-list editor", "'Edit steps' on own recipe", "Preparation flows then Main listed with title, duration, ingredient and issue counts", pri="P1", pre=M + " | Owns recipe"),
    tc("Step list", "Add first step", "Empty recipe > '+ Add the first step'", "Step form opens; saved step appears", pre=M + " | Owns recipe"),
    tc("Step list", "Add preparation flow", "'+ New preparation flow'", "New prep flow added", pre=M + " | Owns recipe"),
    tc("Step list", "Reorder with up/down", "Move step up and down", "Order changes and autosaves", pri="P1", pre=M + " | Owns recipe"),
    tc("Step list", "Edit step full-screen form", "Tap a row | edit fields | back", "Changes saved", pre=M + " | Owns recipe"),
    tc("Step list", "Duplicate and delete", "Duplicate a step | Delete with confirm | Undo", "Copy created | deleted | undo restores", pre=M + " | Owns recipe"),
    tc("Step list", "Undo / redo", "Make 3 changes | undo x3 | redo", "Changes reverse and reapply", pre=M + " | Owns recipe"),
    tc("Step list", "Branches read-only", "Recipe with a condition", "Structure of groups with checks/branches is read-only with tablet/computer message", typ=N, pre=M + " | Owns recipe"),
    tc("Readiness", "Readiness sheet", "Tap readiness badge / 'Show me'", "'Ready to cook' or issue list; 'Show ›' scrolls; 'Fix in Edit steps' opens editor", pre=M + " | Owns recipe"),
    tc("Navbar", "⋯ menu contains Order, Recipe Chat, Share", "Open recipe ⋯ menu", "Items moved into menu", typ=UI),
    tc("AI", "AI Generate sheet", "Tap '✨ AI Generate' on Recipe Process", "Sheet titled '✨ AI Generate'; 'Buy credits' shown as a button", typ=UI),
    tc("Me sheet", "Buy credits highlighted", "Tap Me", "'Buy AI credits' is first, highlighted with a 'Buy' pill; opens the credits page", typ=UI, pri="P1"),
    tc("Dialogs", "Dialogs as bottom sheets", "Open confirm, share, feedback, order dialogs", "Slide up from bottom; centred on desktop", typ=UI),
    tc("Input", "No zoom on input focus (iOS)", "Focus inputs on iPhone Safari", "Page does not zoom (16px inputs)", typ=UI),
    tc("Input", "Keyboard does not cover input", "Open assistant / step form and type", "Input stays above keyboard", typ=UI),
    tc("Touch", "Tap targets >= 44px", "Tap small icons (close, ⋯, steppers)", "Easy to hit; no mis-taps", typ=UI, pri="P3"),
    tc("Safe areas", "Notch / home bar safe areas", "On a notched phone view tab bar and sheets", "Nothing hidden behind notch or home bar", typ=UI, pri="P3"),
    tc("Admin", "Feedback inbox usable on phone", "Admin opens Feedback inbox on phone", "List and detail usable", pre="Phone | " + ADM, pri="P3"),
]
for _c in MOB:
    _c["plat"] = "Mobile"

# ------------------------------------------------------------------ SECURITY & NON-FUNCTIONAL
SEC_ = [
    tc("Access control", "Edit another user's recipe via API", "With User B token send PUT /api/v1/process-templates/<User A id>", "403 Forbidden", typ=SEC, pri="P1", pre="User B token | User A recipe id"),
    tc("Access control", "Read another user's private recipe", "User B GET /api/v1/process-templates/<private id>", "403", typ=SEC, pri="P1", pre="User B token"),
    tc("Access control", "List another user's recipes", "User B GET /api/v1/process-templates/user/<User A id>", "403", typ=SEC, pre="User B token"),
    tc("Access control", "Admin API with user token", "User A calls GET /api/v1/admin/config", "403", typ=SEC, pri="P1", pre="User A token"),
    tc("Access control", "No token", "Call any /api/v1 endpoint without Authorization", "401 with no login popup", typ=SEC),
    tc("Access control", "Tampered JWT", "Change one character of the token | call /auth/me", "401", typ=SEC),
    tc("Access control", "Other user's order / purchase", "User B GET /api/v1/recipe-orders/<User A order>", "Not found", typ=SEC, pre="User B token"),
    tc("Limits", "General rate limit", "Send 300+ requests in a minute", "429 with Retry-After", typ=SEC, pri="P3"),
    tc("Limits", "Body over 5 MB", "POST a 6 MB JSON body", "413 PAYLOAD_TOO_LARGE", typ=SEC),
    tc("Limits", "Field limits enforced by server", "Send name of 300 chars via API", "VALIDATION_FAILED", typ=SEC),
    tc("Errors", "No stack traces", "Trigger 400/404/500 errors", "Response has code + message only; no stack trace", typ=SEC),
    tc("Errors", "Duplicate record message", "Create a duplicate that hits a unique key", "409 'This record already exists.'", typ=N, pri="P3"),
    tc("CORS", "Unlisted origin blocked", "Call API from a page on an unlisted origin", "Browser blocks (no CORS headers)", typ=SEC, pri="P3"),
    tc("XSS", "Script in text fields", "Use <script>alert(1)</script> as recipe name, step text, feedback title", "Shown as text; never executes (incl. public page)", typ=SEC, pri="P1"),
    tc("Network", "Slow network", "Throttle to Slow 3G | browse library, open recipe", "Loading states shown; no broken UI", typ=P),
    tc("Network", "Offline mid-action", "Go offline while saving / sending", "Clear error and retry; no data loss", typ=N),
    tc("Performance", "Library load time", "Open My Recipes with 50+ recipes", "First cards within ~2 s", typ=P, pri="P3"),
    tc("Browsers", "Cross-browser check", "Run smoke on Chrome, Edge, Firefox, Safari (iOS)", "No browser-specific failures", typ=UI),
]

# ------------------------------------------------------------------ REGRESSION CHECKLIST
REG = [
    tc("Core logic", "Readiness rules match web and phone", "Create same blocker on desktop and phone", "Same issues reported (shared packages/core)", typ=R, pri="P1"),
    tc("Core logic", "Recipe export/import round-trip", "Export > import > compare", "Identical structure", typ=R, pri="P1", plat="Web"),
    tc("Core logic", "Ingredient scaling", "Cook mode 2x on recipe with fractional amounts", "Correct doubled amounts", typ=R),
    tc("Autosave", "Autosave + conflict + recovery", "Run EDT autosave cases", "All pass", typ=R, pri="P1", plat="Web"),
    tc("Credits", "Credits ledger consistent", "Note balance | run AI job | cancel/fail one job", "Spent = settled cost; failed job credits returned; never negative from AI", typ=R, pri="P1"),
    tc("Sharing", "Private kills share link", "Make public > copy link > make private > open link", "Link no longer works", typ=R, pri="P1"),
    tc("Auth", "AI key error keeps session", "Bad provider key > run AI", "User stays signed in", typ=R, pri="P1"),
    tc("Mobile", "Phone tabs and editor gate", "Run MOB tabs + editor cases", "All pass", typ=R, pri="P1", plat="Mobile"),
    tc("Versions", "Main version promotion", "Delete main version", "Newest remaining becomes main", typ=R),
    tc("AI models", "Removed model does not break levels", "Admin deletes a model in use", "Levels fall back; no errors for users", typ=R),
    tc("Discover", "Copy is independent", "Edit a copied recipe", "Original unchanged", typ=R),
    tc("Narration", "Stale narration flag", "Edit step text after narration", "Marked stale", typ=R),
]

SHEETS = [
    {"sheet": "Settings, Credits & Feedback", "prefix": "SET", "module": "Settings", "pre": U, "cases": SET},
    {"sheet": "Admin", "prefix": "ADM", "module": "Admin", "pre": ADM, "cases": ADMIN},
    {"sheet": "Mobile & Responsive", "prefix": "MOB", "module": "Mobile", "pre": M, "cases": MOB},
    {"sheet": "Security & Non-functional", "prefix": "SEC", "module": "Security", "pre": U + " | API tool (Postman / curl) for API cases", "cases": SEC_},
    {"sheet": "Regression Checklist", "prefix": "REG", "module": "Regression", "pre": U, "cases": REG},
]
