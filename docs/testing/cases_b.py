# -*- coding: utf-8 -*-
"""Full regression part B: Process view & Cook, AI, Assistant, Sharing, Shop, Recipe Ordering."""
from tc import tc

F, N, R, UI, SEC, P = "Functional", "Negative", "Regression", "UI", "Security", "Performance"
U = "Signed in as User A (regular, verified)"
OWN = U + " | User A owns the test recipe"
AIP = OWN + " | 30+ AI credits"
READY = OWN + " | Recipe has no readiness blockers"

# ------------------------------------------------------------------ PROCESS VIEW & COOK
PV = [
    tc("Process view", "Sections and jump links", "Open Process view | Click Ingredients, Steps, Nutrition links", "Page scrolls to each section", pri="P1"),
    tc("Process view", "Hero stats", "Check title, total time, step count", "Values match the recipe data"),
    tc("Process view", "Ingredients totalled across steps", "Use 100 g onion in two steps", "Ingredients list shows 200 g onion once", pri="P1"),
    tc("Process view", "Preparation cards and outputs", "Recipe with a preparation flow", "Prep flow shown as a card with its output; continuation links work"),
    tc("Process view", "Condition card branch links", "Recipe with a condition", "Check card shows Yes/No branch links that jump correctly"),
    tc("Process view", "Collapsible sections and stage chips", "Collapse/expand sections | click stage chips", "Sections toggle; chips navigate", typ=UI),
    tc("Process view", "Owner links to editor", "As owner click 'Open this step in the editor'", "Editor opens with that step selected", plat="Web"),
    tc("Process view", "Empty steps state", "Recipe with no steps (owner, desktop) | on phone | as non-owner",
       "'Open the Recipe Editor' / '✏️ Add steps' / 'Add steps from a tablet or computer' respectively"),
    tc("Process view", "Non-owner banners", "As User B open User A public recipe | then after adding it",
       "'Viewing someone else's recipe' banner | then 'You already have this recipe'", pre="Signed in as User B"),
    tc("Process view", "Print", "Click Print", "Print preview shows a clean recipe layout", typ=UI, plat="Web", pri="P3"),
    tc("Nutrition", "Add nutrition", "Click 'Add nutrition' | Fill Calories, Protein, Carbs, Fat, Fiber, Sodium, Servings | Save", "Values and macro bar shown", pri="P1"),
    tc("Nutrition", "Non-numeric nutrition input", "Type 'abc' in Calories | Save", "Should be rejected or ignored - must NOT display NaN (known risk)", typ=N, pri="P1"),
    tc("Nutrition", "Negative nutrition values", "Enter -50 calories | Save", "Rejected or flagged; no negative totals displayed", typ=N),
    tc("Nutrition", "Nutrition draft and discard", "Edit nutrition | navigate away | return | Discard", "Draft restored on return | Discard reverts"),
    tc("Nutrition", "Estimated badge and explanation", "Recipe with AI-estimated nutrition | open 'How this was estimated'", "Estimated badge + explanation shown", pri="P3"),
    tc("Storyboard", "Storyboard images and prompt", "Recipe with visuals | open 'Image prompt' disclosure", "Images per step; prompt text shows", pri="P3"),
    tc("Cook mode", "Cook mode blocked by blockers", "Recipe with blockers > Cook mode", "Dialog lists up to 4 blockers and can jump to the first", typ=N, pri="P1", pre=OWN),
    tc("Cook mode", "Prep sheet scaling", "Cook mode | pick 0.5x, 1x, 2x, 3x", "Ingredient amounts scale on the prep sheet; step text keeps original amounts", pri="P1", pre=READY),
    tc("Cook mode", "Ingredient checklist", "Tick ingredients on prep sheet", "Items tick/untick", pre=READY),
    tc("Cook mode", "Slideshow navigation buttons", "Start cooking | Next / Prev / Play-Pause", "Steps advance; auto-play pauses/resumes", pri="P1", pre=READY),
    tc("Cook mode", "Slideshow keyboard keys", "Use ← → Space Esc", "Prev / Next / Play-Pause / Exit", plat="Web", pre=READY),
    tc("Cook mode", "Branch choice on condition", "Reach a condition step", "Choose Yes/No; slideshow follows the branch", pre=READY),
    tc("Cook mode", "Screen stays awake", "On phone start cook mode and leave idle past screen timeout", "Screen does not sleep", plat="Mobile", pre=READY),
    tc("Cook mode", "Finish screen", "Reach the last step", "'Nice cooking!' with share offer", pri="P3", pre=READY),
    tc("Timers", "Start / pause / resume / clear timer", "On a step with duration use each control", "Timer behaves correctly", pri="P1", pre=READY),
    tc("Timers", "Multiple timers run together", "Start timers on two steps", "Both run; other timers listed", pre=READY),
    tc("Timers", "Timer end alert", "Let a 1-minute timer finish", "Beep, vibration (phone) and '⏰ ... time's up' toast", pre=READY),
    tc("Narration", "Narration playback controls", "Recipe with narration | Replay, Mute, speed 0.9-1.5x, toggle on/off, slider", "Each control works", pre=READY),
    tc("Narration", "Autoplay blocked", "Fresh tab where browser blocks autoplay", "'Press Play' message; playing works after tap", pre=READY),
    tc("Narration", "Stale narration", "Change a step text after narration was generated", "Narration marked Stale for that step", typ=R, pre=READY),
    tc("Narration", "Unsaved recipe narration", "Make unsaved edits | open cook mode", "'Save the recipe to enable narration'", pre=READY, pri="P3"),
]

# ------------------------------------------------------------------ AI
AI = [
    tc("AI menu", "AI menu items and credit footer", "Open AI menu in editor", "AI Recipe Creation, Create Flow from Text, Edit Process with AI, Visualize, Narration, Do Everything, View Visuals | credits shown", plat="Web", pre=AIP),
    tc("AI menu", "Running low credits note", "User with 10 or fewer credits opens AI menu", "'Running low' note with 'Buy credits' link", pre=OWN + " | <= 10 credits"),
    tc("AI creation", "Choose outputs", "Open AI Recipe Creation | try Process only, Visualize, Narration, Complete", "Estimate updates per choice", pre=AIP, pri="P1"),
    tc("AI creation", "Recipe text max 8000 with counter", "Paste 8100 chars", "Limited to 8000; counter visible", typ=N, pre=AIP),
    tc("AI creation", "Estimate shown before spending", "Open the creation dialog", "Credit range shown | no credits deducted yet", pre=AIP, pri="P1"),
    tc("AI creation", "Progress and run in background", "Start creation | click 'Run in background' | navigate elsewhere | come back", "Progress continues; pill in navbar; result available on return", pre=AIP, pri="P1"),
    tc("AI creation", "Review & Edit draft", "When draft ready click 'Review & Edit'", "Draft flow opens for editing before approval", plat="Web", pre=AIP),
    tc("AI creation", "Approve & Continue runs visuals and narration", "Approve with chosen quality", "Visuals and narration run in parallel; credits reserved then settled", pre=AIP, pri="P1"),
    tc("AI creation", "No image/speech credits before approval", "Note balance | Start Complete creation | check balance before approving", "Only text credits used before approval", typ=R, pre=AIP),
    tc("AI creation", "Discard draft", "Click Discard > confirm", "Draft removed; recipe unchanged", pre=AIP),
    tc("AI creation", "Existing assets: skip vs replace", "Approve on a recipe that already has images | choose Skip existing, then Regenerate", "Skip keeps existing images; Regenerate replaces them", pre=AIP),
    tc("AI creation", "Retry a failed task with cooldown", "Force a task failure (e.g. admin disables model) | Retry", "Retry available with quality choice and cooldown", typ=N, pre=AIP),
    tc("AI creation", "Second start reuses open workflow", "Start creation twice on same recipe (two tabs)", "Second returns the same workflow; no double charge", typ=R, pre=AIP),
    tc("AI creation", "Connection lost during progress", "Go offline briefly during progress", "'Connection lost — retrying...' then resumes", typ=N, pre=AIP),
    tc("AI creation", "Unapplied result offered again", "Finish a generation without applying | close and reopen recipe", "Finished result offered for review again", typ=R, pre=AIP),
    tc("Generate/Edit", "Generate new flow from text", "'Create Flow from Text' | enter recipe | run | apply", "New MAIN flow replaces old one after confirm", plat="Web", pre=AIP, pri="P1"),
    tc("Generate/Edit", "Edit current flow", "'Edit Process with AI' | 'add salt to step 2' | Apply", "Minimal edit applied; Undo reverts", plat="Web", pre=AIP, pri="P1"),
    tc("Generate/Edit", "Empty text errors", "Run with empty text in each mode", "'Describe the change...' / 'Enter a recipe...'", typ=N, plat="Web", pre=AIP),
    tc("Generate/Edit", "AI needs more detail", "Edit with a vague prompt like 'make it better'", "'Rephrase' or 'Generate a new flow instead' offered", typ=N, plat="Web", pre=AIP),
    tc("Generate/Edit", "Discard edit result", "Run edit | Discard > confirm", "No change applied", plat="Web", pre=AIP),
    tc("Refine", "Refine my flow", "Hand-made flow > 'Refine my flow first' | review", "'Keep my flow' keeps original; 'Apply refined flow' replaces", plat="Web", pre=AIP),
    tc("Visualize", "Visualize with cost confirmation", "Visualize | pick image quality | confirm", "Cost shown before run | images appear per step", pre=AIP, pri="P1"),
    tc("Visualize", "Update vs Redo visuals", "Fix one image | run 'Update visuals' | then 'Redo visuals'", "Update keeps fixed image; Redo replaces every image", typ=R, pre=AIP),
    tc("Visualize", "Fix a step image", "Step > 'Fix this image' | feedback text | run", "New image drawn using feedback", pre=AIP),
    tc("Visualize", "Fix feedback validation", "Submit empty feedback | 1100-char feedback", "Rejected (empty) / limited to 1000", typ=N, pre=AIP),
    tc("Visualize", "Revert a fix", "After a fix click undo/revert", "Previous image restored | only the latest fix can be reverted", pre=AIP),
    tc("Narration", "Generate narration", "AI menu > Narration | run", "Audio created per step; plays in cook mode", pre=AIP),
    tc("Narration", "Narration reused when unchanged", "Run narration twice without changing text", "Second run reuses audio; no extra charge", typ=R, pre=AIP),
    tc("Quality", "Per-run quality picker", "Open run model picker | choose Low/Medium/High images", "Unavailable levels marked; chosen level used", pre=AIP),
    tc("Quality", "Low credits drop to lower level", "User with few credits requests High images", "Falls back to lower level / free fallback with notice", typ=R, pre=OWN + " | ~5 credits"),
    tc("Quality", "No credits", "User with 0 credits runs AI", "Clear message to buy credits; nothing charged", typ=N, pre=OWN + " | 0 credits"),
    tc("Jobs", "One job per recipe", "Start a generation | start another on same recipe", "Second reuses the running job", typ=R, pre=AIP),
    tc("Jobs", "Too many jobs (AI_BUSY)", "Start more than 10 AI jobs across recipes quickly", "429 'AI is busy' message; existing jobs continue", typ=N, pre=AIP, pri="P3"),
    tc("Jobs", "Job indicator navigation", "Have a job awaiting review | click pill", "Opens recipe (editor on desktop, Process view on phone)", pre=AIP),
    tc("Jobs", "Stale job credits released", "Kill backend during a job | restart and wait 15+ min", "Job marked failed; reserved credits returned", typ=R, pre=AIP, pri="P3"),
    tc("Errors", "AI provider error message", "Admin disables all models for a capability | run it", "Friendly AI_UNAVAILABLE message; user not logged out", typ=N, pre=AIP),
]

# ------------------------------------------------------------------ ASSISTANT
AS = [
    tc("Open", "Open from library (All recipes scope)", "Click '✨ Ask AI' on My Recipes", "Drawer opens in 'All recipes' scope with starter chips", pri="P1"),
    tc("Open", "Open from recipe (single scope)", "Recipe Tool > Ask AI", "Scope is that recipe; starters differ", pri="P1", pre=OWN),
    tc("Chat", "Send a message", "Type question | Send", "Typing indicator, then reply | Send disabled while waiting", pri="P1"),
    tc("Chat", "Send disabled when empty", "Clear the box", "Send button disabled", typ=N),
    tc("Chat", "Message max 4000", "Paste 4100 chars", "Limited to 4000; counter near limit", typ=N),
    tc("Chat", "Focus chips", "Toggle Low sodium + High protein | send", "Reply reflects the chosen focus"),
    tc("Chat", "Starter chips", "Click a starter chip", "Prompt is sent"),
    tc("Chat", "Recipe links and follow-ups", "Ask about own recipes | click a recipe link | click a follow-up chip", "Link opens recipe; follow-up sends"),
    tc("Chat", "Failed send retry/edit", "Go offline | send | go online | Retry; also try Edit", "Retry resends; Edit puts text back in box | nothing saved on failure", typ=N),
    tc("Chat", "AI quality for chat", "Change the chat quality dropdown", "Used for next message", pri="P3"),
    tc("Chat", "Medical disclaimer shown", "Open drawer", "'AI suggestions aren't medical advice.'", typ=UI, pri="P3"),
    tc("Chat", "New chat", "Click New chat > confirm", "Thread cleared"),
    tc("Chat", "Close with Esc", "Press Esc", "Drawer closes", plat="Web", pri="P3"),
    tc("Chat", "History persists", "Chat | reload page | reopen", "Previous messages shown (latest 30)"),
    tc("Health", "Health profile used", "Set allergy 'peanut' with 'Use in AI chat' on | ask for snack ideas", "Suggestions avoid peanuts | header shows profile line with Edit link"),
    tc("Health", "Health profile link", "Click Set up / Edit in header", "Opens /kitchen/settings#diet-health"),
    tc("Apply", "Apply suggestion as new version (owner)", "Ask to improve own recipe | tick suggestions | add extra text (max 500) | 'new version'", "New version created and opened in AI-edit review", pre=OWN, pri="P1"),
    tc("Apply", "Apply suggestion here (owner)", "Same but choose 'apply here'", "Changes applied to current version after review", pre=OWN),
    tc("Apply", "Non-owner apply copies first", "As User B on User A's recipe apply suggestions", "Recipe added to User B kitchen, changes applied to the copy only", typ=SEC, pre="Signed in as User B"),
    tc("Mobile", "Assistant full screen on phone", "Open Ask AI on phone | focus input", "Full-screen; input stays above keyboard; no zoom on focus", typ=UI, plat="Mobile"),
]

# ------------------------------------------------------------------ SHARING
SH = [
    tc("Share dialog", "Copy link", "Open Share on a public recipe | Copy link", "'✓ Copied' and link on clipboard", pri="P1", pre=OWN + " | Recipe is public"),
    tc("Share dialog", "Social targets", "Click WhatsApp, Facebook, X, Telegram, Reddit, LinkedIn, Pinterest, Email", "Each opens with the link prefilled", pre=OWN + " | Recipe is public"),
    tc("Share dialog", "Native share on phone", "On phone tap the native share button", "OS share sheet opens", plat="Mobile", pre=OWN + " | Recipe is public"),
    tc("Share dialog", "Private recipe cannot be shared", "Try sharing a private recipe", "'Make this recipe public before sharing it.'", typ=N, pre=OWN),
    tc("Public page", "Public page signed out", "Open /r/:token in private window", "Name, nutrition, ingredients, steps, Share | 'Cook it step by step: sign up free' + Log in", pri="P1",
       pre="User A has a public recipe | Signed out"),
    tc("Public page", "Public page signed in", "Open /r/:token signed in as User B", "'Find it in Discover' button", pre="Signed in as User B"),
    tc("Public page", "Author first name only", "Check author on public page", "Only first name shown", typ=SEC),
    tc("Public page", "Revoked link", "Make recipe private | open old link", "'This recipe isn't shared any more'", typ=SEC, pri="P1"),
    tc("Public page", "Random token", "Open /r/notarealtoken", "Same 'not shared' message (no info leak)", typ=SEC, pre="Signed out"),
    tc("Public page", "Shows main version only", "Change main version | reload public page", "Public page shows the new main version"),
    tc("Public page", "Link preview", "Paste /s/:token link into a chat app", "Preview card with recipe title/image", pri="P3"),
    tc("Publish", "Publish anyway with blockers", "Recipe with blockers > Publish", "Button reads 'Publish anyway'", pre=OWN),
]

# ------------------------------------------------------------------ PANTRY, SHOP, ORDERS
SHOP = [
    tc("Pantry", "Ingredients list and search", "Open Ingredients | search an item | clear", "Matching items; clear restores; cards show 'Last updated'", pri="P1"),
    tc("Pantry", "Equipment list", "Open Equipment", "Owned equipment shown"),
    tc("Pantry", "Pantry empty / no match states", "Empty pantry user | search nonsense", "'No ingredients in your kitchen' + Shop link | 'No matching items' + Clear", typ=N),
    tc("Shop", "Filter by type", "Choose All / Ingredients / Equipment", "List filters; URL ?type= updates and survives reload", pri="P1"),
    tc("Shop", "Search items", "Search in shop", "Matching items only"),
    tc("Shop", "Add to cart and add one more", "Click '+ Add to cart' then '+ Add one more'", "In-cart chip shows quantity 2", pri="P1"),
    tc("Cart", "Open cart via URL", "Open /kitchen/shop?cart=open", "Cart drawer open"),
    tc("Cart", "Change quantity and unit", "Change qty to 3 | change unit", "Line total and subtotal update", pri="P1"),
    tc("Cart", "Quantity 0 asks to remove", "Set qty to 0", "Confirm remove; item removed on confirm", typ=N),
    tc("Cart", "Negative / non-numeric quantity", "Type -2 or 'abc'", "Rejected or treated as remove prompt; no negative totals", typ=N),
    tc("Cart", "Remove item", "Click remove > confirm", "Item gone; totals update"),
    tc("Checkout", "Demo payment success", "Proceed to payment | Approve", "Success | order in Shop Orders | pantry stock increased | cart emptied", pri="P1"),
    tc("Checkout", "Demo payment failure", "Proceed to payment | Decline", "Failure message | cart kept | no order created", typ=N),
    tc("Checkout", "Total in rupees", "Check total label", "'Proceed to payment · ₹X' matches subtotal", typ=UI),
    tc("Orders", "Orders tabs", "Open Orders | All, Recipe Orders, Shop Orders", "Correct lists; each tab has own empty/error state"),
    tc("Orders", "Recipe order actions", "On a recipe order: View receipt, Track order, Continue order", "Each opens the matching order screen"),
    tc("Orders", "Resume recipe order link in shop", "Leave an order at ingredients step | open Shop", "Link to resume recipe order shown"),
]

# ------------------------------------------------------------------ RECIPE ORDERING (DEMO)
ORD = [
    tc("Start", "Order opens coming-soon dialog", "Click Order on own ready recipe", "'Coming soon' dialog with 'Try the demo →'", pri="P1", pre=READY),
    tc("Start", "Blockers stop ordering", "Click Order on recipe with blockers", "Blocked with list of issues", typ=N, pre=OWN),
    tc("Start", "Non-owner cannot order", "User B tries to order User A's public recipe", "Must add to own recipes first", typ=SEC, pre="Signed in as User B"),
    tc("Confirm", "Servings stepper 1-50", "Use − at 1 and + at 50 | type 0 and 51", "Stays within 1..50", typ=N, pre=READY),
    tc("Confirm", "Address required fields", "Leave recipient/line 1/city/postal empty | continue", "'Please complete the delivery address...'", typ=N, pre=READY, pri="P1"),
    tc("Confirm", "Optional address fields", "Fill only required fields", "Can continue", pre=READY),
    tc("Confirm", "Confirm checkbox required", "Fill address, leave 'I confirm' unticked", "Cannot continue", typ=N, pre=READY),
    tc("Confirm", "Save as default address", "Tick 'Save as default' | start another order", "Address prefilled next time", pre=READY),
    tc("Confirm", "Notes max 1000", "Paste 1100 chars", "Limited to 1000", typ=N, pre=READY, pri="P3"),
    tc("Ingredients", "Availability lines", "Reach ingredients step", "Each line shows required / in kitchen / missing / reserved; Short or In stock", pre=READY, pri="P1"),
    tc("Ingredients", "Buy missing and return", "Click 'Buy missing' | pay in shop | return", "Missing items added to cart; back on step and Re-check shows In stock", pre=READY),
    tc("Ingredients", "Continue blocked until in stock", "With missing items click Continue to payment", "Disabled / blocked", typ=N, pre=READY),
    tc("Ingredients", "Estimated conversion badge", "Recipe uses cups, pantry in grams", "'≈ estimated conversion' badge", pre=READY, pri="P3"),
    tc("Payment", "Approve payment", "Choose Approve", "Status CONFIRMED; receipt shown; stock used once", pre=READY, pri="P1"),
    tc("Payment", "Decline payment releases stock", "Choose Decline", "PAYMENT_FAILED | reserved ingredients released | 'Reserve ingredients again & retry' works", typ=N, pre=READY),
    tc("Tracking", "Advance tracking stages", "Track > Next stage repeatedly / Auto-play", "PREPARING > QUALITY_CHECK > OUT_FOR_DELIVERY > COMPLETING > COMPLETED", pre=READY),
    tc("Cancel", "Cancel before preparing", "Cancel order at confirm or payment step > confirm", "Status CANCELLED; reservations released; 'Keep order' keeps it", pre=READY),
    tc("Cancel", "Cannot cancel after preparing", "Advance to PREPARING | try cancel", "Cancel not offered / rejected", typ=N, pre=READY),
    tc("Edit", "Editing order returns to DRAFT", "At payment step go back and change servings", "Order back to DRAFT; must re-check ingredients", typ=R, pre=READY),
    tc("Errors", "Order not found", "Open /kitchen/recipe-orders/999999/confirm", "'Order not found' state", typ=N),
    tc("Errors", "Another user's order", "User B opens User A's order URL", "Not found (no data shown)", typ=SEC, pre="Signed in as User B"),
]

SHEETS = [
    {"sheet": "Process View & Cook Mode", "prefix": "PRC", "module": "Process View", "pre": OWN, "cases": PV},
    {"sheet": "AI Features", "prefix": "AI", "module": "AI", "pre": AIP, "cases": AI},
    {"sheet": "Assistant", "prefix": "AST", "module": "Assistant", "pre": U, "cases": AS},
    {"sheet": "Sharing & Public", "prefix": "SHR", "module": "Sharing", "pre": OWN + " | Recipe is public", "cases": SH},
    {"sheet": "Pantry, Shop & Orders", "prefix": "SHP", "module": "Shop", "pre": U, "cases": SHOP},
    {"sheet": "Recipe Ordering (Demo)", "prefix": "ORD", "module": "Recipe Ordering", "pre": READY, "cases": ORD},
]
