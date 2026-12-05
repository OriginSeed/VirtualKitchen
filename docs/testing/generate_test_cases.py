# -*- coding: utf-8 -*-
"""Generate the VirtualKitchen manual test-case workbooks.

Writes two files next to this script:
  Smoke_Overview.xlsx  - quick happy-path pass (Summary + Smoke Tests)
  Full_Regression.xlsx - every action, one sheet per feature + Summary

Standard library only (no openpyxl). Edit the case lists in cases_*.py and
re-run:  python docs/testing/generate_test_cases.py
"""
import os
import sys
import zipfile
from datetime import date
from xml.sax.saxutils import escape

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import cases_smoke  # noqa: E402
import cases_a  # noqa: E402
import cases_b  # noqa: E402
import cases_c  # noqa: E402

# --------------------------------------------------------------------------
# Columns
# --------------------------------------------------------------------------
COLUMNS = [
    ("TC ID", 11), ("Module", 16), ("Feature / Area", 20), ("Test Case Name", 34),
    ("Description / Objective", 38), ("Preconditions", 28), ("Test Steps", 48),
    ("Test Data", 24), ("Expected Result", 46), ("Priority", 9), ("Type", 12),
    ("Platform", 10), ("Actual Result", 30), ("Status", 11), ("Tester", 14),
    ("Executed On", 13), ("Bug ID", 11), ("Remarks", 26),
]
STATUS_COL = "N"
PRIORITY_COL = "J"
TYPE_COL = "K"
PLATFORM_COL = "L"
LAST_COL = "R"
STATUSES = ["Not Run", "Pass", "Fail", "Blocked", "N/A"]
TYPES = ["Smoke", "Functional", "Negative", "Regression", "UI", "Security", "Performance"]
DV_ROWS = 1000  # dropdowns extend past the last case so testers can add rows


def col_letter(i):
    s = ""
    i += 1
    while i:
        i, r = divmod(i - 1, 26)
        s = chr(65 + r) + s
    return s


def x(text):
    return escape(str(text), {'"': "&quot;"})


def quote_sheet(name):
    return "'" + name.replace("'", "''") + "'"


# --------------------------------------------------------------------------
# Cell helpers
# --------------------------------------------------------------------------
# style ids (see STYLES_XML cellXfs order)
S_DEFAULT, S_HEADER, S_BODY, S_TITLE, S_LABEL, S_PCT, S_CENTER, S_INPUT, S_NUM, S_PLAIN_HEADER = range(10)


def cell_str(ref, value, style):
    if value is None or value == "":
        return '<c r="%s" s="%d"/>' % (ref, style)
    return '<c r="%s" s="%d" t="inlineStr"><is><t xml:space="preserve">%s</t></is></c>' % (
        ref, style, x(value))


def cell_formula(ref, formula, style):
    return '<c r="%s" s="%d"><f>%s</f></c>' % (ref, style, x(formula))


def cell_num(ref, value, style):
    return '<c r="%s" s="%d"><v>%s</v></c>' % (ref, style, value)


# --------------------------------------------------------------------------
# Sheet builders
# --------------------------------------------------------------------------
def numbered(text):
    """'a | b | c' -> '1. a\\n2. b\\n3. c'"""
    parts = [p.strip() for p in str(text).split(" | ") if p.strip()]
    if len(parts) <= 1:
        return parts[0] if parts else ""
    return "\n".join("%d. %s" % (i + 1, p) for i, p in enumerate(parts))


def bulleted(text):
    parts = [p.strip() for p in str(text).split(" | ") if p.strip()]
    if len(parts) <= 1:
        return parts[0] if parts else ""
    return "\n".join("- " + p for p in parts)


def case_rows(sheet):
    rows = []
    for i, c in enumerate(sheet["cases"]):
        tc_id = "%s-%03d" % (sheet["prefix"], i + 1)
        desc = c.get("desc") or ("Verify " + c["name"][0].lower() + c["name"][1:])
        pre = c.get("pre") or sheet.get("pre", "")
        rows.append([
            tc_id, sheet["module"], c["feature"], c["name"], desc, bulleted(pre),
            numbered(c["steps"]), c.get("data", ""), bulleted(c["expected"]),
            c.get("pri", "P2"), c.get("typ", "Functional"), c.get("plat", "Both"),
            "", "Not Run", "", "", "", "",
        ])
    return rows


def testcase_sheet_xml(rows):
    n = len(rows) + 1
    out = ['<?xml version="1.0" encoding="UTF-8" standalone="yes"?>',
           '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
           'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">',
           '<sheetPr><pageSetUpPr fitToPage="1"/></sheetPr>',
           '<dimension ref="A1:%s%d"/>' % (LAST_COL, n),
           '<sheetViews><sheetView workbookViewId="0" zoomScale="90">'
           '<pane xSplit="4" ySplit="1" topLeftCell="E2" activePane="bottomRight" state="frozen"/>'
           '<selection pane="topRight"/><selection pane="bottomLeft"/>'
           '<selection pane="bottomRight" activeCell="E2" sqref="E2"/></sheetView></sheetViews>',
           '<sheetFormatPr defaultRowHeight="15"/>', '<cols>']
    for i, (_, w) in enumerate(COLUMNS):
        out.append('<col min="%d" max="%d" width="%d" customWidth="1"/>' % (i + 1, i + 1, w))
    out.append('</cols><sheetData>')
    out.append('<row r="1" ht="30" customHeight="1">' + "".join(
        cell_str(col_letter(i) + "1", h, S_HEADER) for i, (h, _) in enumerate(COLUMNS)) + '</row>')
    center_cols = {0, 9, 10, 11, 13, 15, 16}
    for r, row in enumerate(rows, start=2):
        cells = []
        for i, v in enumerate(row):
            style = S_CENTER if i in center_cols else S_BODY
            if i in (12, 14, 15, 16, 17):
                style = S_INPUT if i not in center_cols else S_CENTER
            cells.append(cell_str("%s%d" % (col_letter(i), r), v, style))
        out.append('<row r="%d">%s</row>' % (r, "".join(cells)))
    out.append('</sheetData>')
    out.append('<autoFilter ref="A1:%s%d"/>' % (LAST_COL, n))
    rng = "%s2:%s%d" % (STATUS_COL, STATUS_COL, DV_ROWS)
    out.append('<conditionalFormatting sqref="%s">' % rng)
    for prio, (val, dxf) in enumerate([("Pass", 0), ("Fail", 1), ("Blocked", 2), ("N/A", 3)], start=1):
        out.append('<cfRule type="cellIs" dxfId="%d" priority="%d" operator="equal">'
                   '<formula>"%s"</formula></cfRule>' % (dxf, prio, val))
    out.append('</conditionalFormatting>')
    prng = "%s2:%s%d" % (PRIORITY_COL, PRIORITY_COL, DV_ROWS)
    out.append('<conditionalFormatting sqref="%s"><cfRule type="cellIs" dxfId="4" priority="5" '
               'operator="equal"><formula>"P1"</formula></cfRule></conditionalFormatting>' % prng)

    def dv(col, values):
        return ('<dataValidation type="list" allowBlank="1" showInputMessage="1" showErrorMessage="1" '
                'sqref="%s2:%s%d"><formula1>"%s"</formula1></dataValidation>'
                % (col, col, DV_ROWS, x(",".join(values))))
    out.append('<dataValidations count="4">')
    out.append(dv(STATUS_COL, STATUSES))
    out.append(dv(PRIORITY_COL, ["P1", "P2", "P3"]))
    out.append(dv(TYPE_COL, TYPES))
    out.append(dv(PLATFORM_COL, ["Web", "Mobile", "Both"]))
    out.append('</dataValidations>')
    out.append('<pageMargins left="0.3" right="0.3" top="0.5" bottom="0.5" header="0.3" footer="0.3"/>')
    out.append('<pageSetup orientation="landscape" fitToWidth="1" fitToHeight="0"/>')
    out.append('</worksheet>')
    return "".join(out)


def summary_sheet_xml(title, sheet_names, legend_rows):
    """Summary: run details block, live status table per sheet, legend."""
    rows = []  # list of (row_number, [cells xml]) ; built manually
    merges = []
    r = 1
    rows.append((r, [cell_str("A1", title, S_TITLE)]))
    merges.append("A1:I1")
    r = 3
    details = ["Application", "Build / Version", "Environment URL", "Test Cycle",
               "Start Date", "End Date", "Test Lead", "Testers"]
    prefill = {"Application": "VirtualKitchen (web + phone layout)",
               "Start Date": "", "Test Cycle": "Cycle 1"}
    rows.append((r, [cell_str("A%d" % r, "Run Details", S_HEADER), cell_str("B%d" % r, "", S_HEADER)]))
    merges.append("B%d:D%d" % (r, r))
    for d in details:
        r += 1
        rows.append((r, [cell_str("A%d" % r, d, S_LABEL), cell_str("B%d" % r, prefill.get(d, ""), S_INPUT),
                         cell_str("C%d" % r, "", S_INPUT), cell_str("D%d" % r, "", S_INPUT)]))
        merges.append("B%d:D%d" % (r, r))

    r += 2
    hdr = ["Sheet", "Total", "Pass", "Fail", "Blocked", "Not Run", "N/A", "Executed %", "Pass %"]
    rows.append((r, [cell_str("%s%d" % (col_letter(i), r), h, S_HEADER) for i, h in enumerate(hdr)]))
    first = r + 1
    for name in sheet_names:
        r += 1
        q = quote_sheet(name)
        st = "%s!$%s:$%s" % (q, STATUS_COL, STATUS_COL)
        cells = [cell_str("A%d" % r, name, S_LABEL),
                 cell_formula("B%d" % r, "COUNTA(%s!$A:$A)-1" % q, S_NUM)]
        for j, s in enumerate(["Pass", "Fail", "Blocked", "Not Run", "N/A"]):
            cells.append(cell_formula("%s%d" % (col_letter(2 + j), r), 'COUNTIF(%s,"%s")' % (st, s), S_NUM))
        cells.append(cell_formula("H%d" % r, "IFERROR((B%d-F%d)/B%d,0)" % (r, r, r), S_PCT))
        cells.append(cell_formula("I%d" % r, "IFERROR(C%d/(B%d-F%d-G%d),0)" % (r, r, r, r), S_PCT))
        rows.append((r, cells))
    last = r
    r += 1
    tot = [cell_str("A%d" % r, "TOTAL", S_HEADER)]
    for j in range(1, 7):
        col = col_letter(j)
        tot.append(cell_formula("%s%d" % (col, r), "SUM(%s%d:%s%d)" % (col, first, col, last), S_NUM))
    tot.append(cell_formula("H%d" % r, "IFERROR((B%d-F%d)/B%d,0)" % (r, r, r), S_PCT))
    tot.append(cell_formula("I%d" % r, "IFERROR(C%d/(B%d-F%d-G%d),0)" % (r, r, r, r), S_PCT))
    rows.append((r, tot))

    r += 2
    rows.append((r, [cell_str("A%d" % r, "Legend", S_HEADER), cell_str("B%d" % r, "", S_HEADER)]))
    merges.append("B%d:I%d" % (r, r))
    for k, v in legend_rows:
        r += 1
        rows.append((r, [cell_str("A%d" % r, k, S_LABEL), cell_str("B%d" % r, v, S_BODY)]))
        merges.append("B%d:I%d" % (r, r))

    out = ['<?xml version="1.0" encoding="UTF-8" standalone="yes"?>',
           '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
           'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">',
           '<dimension ref="A1:I%d"/>' % r,
           '<sheetViews><sheetView workbookViewId="0" tabSelected="1"/></sheetViews>',
           '<sheetFormatPr defaultRowHeight="15"/>',
           '<cols><col min="1" max="1" width="30" customWidth="1"/>'
           '<col min="2" max="7" width="11" customWidth="1"/>'
           '<col min="8" max="9" width="13" customWidth="1"/></cols><sheetData>']
    for rn, cells in rows:
        out.append('<row r="%d">%s</row>' % (rn, "".join(cells)))
    out.append('</sheetData>')
    out.append('<mergeCells count="%d">%s</mergeCells>' % (
        len(merges), "".join('<mergeCell ref="%s"/>' % m for m in merges)))
    out.append('<pageMargins left="0.5" right="0.5" top="0.5" bottom="0.5" header="0.3" footer="0.3"/>')
    out.append('</worksheet>')
    return "".join(out)


# --------------------------------------------------------------------------
# Package parts
# --------------------------------------------------------------------------
STYLES_XML = (
    '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
    '<styleSheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main">'
    '<numFmts count="1"><numFmt numFmtId="164" formatCode="0.0%"/></numFmts>'
    '<fonts count="4">'
    '<font><sz val="10"/><name val="Calibri"/><family val="2"/></font>'
    '<font><b/><sz val="10"/><color rgb="FFFFFFFF"/><name val="Calibri"/><family val="2"/></font>'
    '<font><b/><sz val="16"/><color rgb="FF1F3864"/><name val="Calibri"/><family val="2"/></font>'
    '<font><b/><sz val="10"/><name val="Calibri"/><family val="2"/></font>'
    '</fonts>'
    '<fills count="5">'
    '<fill><patternFill patternType="none"/></fill>'
    '<fill><patternFill patternType="gray125"/></fill>'
    '<fill><patternFill patternType="solid"><fgColor rgb="FF1F4E78"/><bgColor indexed="64"/></patternFill></fill>'
    '<fill><patternFill patternType="solid"><fgColor rgb="FFDDEBF7"/><bgColor indexed="64"/></patternFill></fill>'
    '<fill><patternFill patternType="solid"><fgColor rgb="FFFFFBEA"/><bgColor indexed="64"/></patternFill></fill>'
    '</fills>'
    '<borders count="2"><border><left/><right/><top/><bottom/><diagonal/></border>'
    '<border><left style="thin"><color rgb="FFBFBFBF"/></left><right style="thin"><color rgb="FFBFBFBF"/></right>'
    '<top style="thin"><color rgb="FFBFBFBF"/></top><bottom style="thin"><color rgb="FFBFBFBF"/></bottom>'
    '<diagonal/></border></borders>'
    '<cellStyleXfs count="1"><xf numFmtId="0" fontId="0" fillId="0" borderId="0"/></cellStyleXfs>'
    '<cellXfs count="10">'
    '<xf numFmtId="0" fontId="0" fillId="0" borderId="0" xfId="0"/>'
    '<xf numFmtId="0" fontId="1" fillId="2" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1">'
    '<alignment horizontal="center" vertical="center" wrapText="1"/></xf>'
    '<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1">'
    '<alignment vertical="top" wrapText="1"/></xf>'
    '<xf numFmtId="0" fontId="2" fillId="0" borderId="0" xfId="0" applyFont="1"/>'
    '<xf numFmtId="0" fontId="3" fillId="3" borderId="1" xfId="0" applyFont="1" applyFill="1" applyBorder="1" applyAlignment="1">'
    '<alignment vertical="top" wrapText="1"/></xf>'
    '<xf numFmtId="164" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1">'
    '<alignment horizontal="center"/></xf>'
    '<xf numFmtId="0" fontId="0" fillId="0" borderId="1" xfId="0" applyBorder="1" applyAlignment="1">'
    '<alignment horizontal="center" vertical="top" wrapText="1"/></xf>'
    '<xf numFmtId="0" fontId="0" fillId="4" borderId="1" xfId="0" applyFill="1" applyBorder="1" applyAlignment="1">'
    '<alignment vertical="top" wrapText="1"/></xf>'
    '<xf numFmtId="1" fontId="0" fillId="0" borderId="1" xfId="0" applyNumberFormat="1" applyBorder="1" applyAlignment="1">'
    '<alignment horizontal="center"/></xf>'
    '<xf numFmtId="0" fontId="3" fillId="0" borderId="1" xfId="0" applyFont="1" applyBorder="1" applyAlignment="1">'
    '<alignment vertical="top" wrapText="1"/></xf>'
    '</cellXfs>'
    '<cellStyles count="1"><cellStyle name="Normal" xfId="0" builtinId="0"/></cellStyles>'
    '<dxfs count="5">'
    '<dxf><font><b/><color rgb="FF006100"/></font><fill><patternFill><bgColor rgb="FFC6EFCE"/></patternFill></fill></dxf>'
    '<dxf><font><b/><color rgb="FF9C0006"/></font><fill><patternFill><bgColor rgb="FFFFC7CE"/></patternFill></fill></dxf>'
    '<dxf><font><b/><color rgb="FF9C5700"/></font><fill><patternFill><bgColor rgb="FFFFEB9C"/></patternFill></fill></dxf>'
    '<dxf><font><color rgb="FF595959"/></font><fill><patternFill><bgColor rgb="FFE7E6E6"/></patternFill></fill></dxf>'
    '<dxf><font><b/><color rgb="FFC00000"/></font></dxf>'
    '</dxfs>'
    '</styleSheet>'
)


def write_workbook(path, sheets):
    """sheets: list of (name, xml, filter_ref_or_None)."""
    for name, _, _ in sheets:
        assert len(name) <= 31 and not any(ch in name for ch in '[]:*?/\\'), name
    ct = ['<?xml version="1.0" encoding="UTF-8" standalone="yes"?>',
          '<Types xmlns="http://schemas.openxmlformats.org/package/2006/content-types">',
          '<Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/>',
          '<Default Extension="xml" ContentType="application/xml"/>',
          '<Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/>',
          '<Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>',
          '<Override PartName="/docProps/core.xml" ContentType="application/vnd.openxmlformats-package.core-properties+xml"/>',
          '<Override PartName="/docProps/app.xml" ContentType="application/vnd.openxmlformats-officedocument.extended-properties+xml"/>']
    for i in range(len(sheets)):
        ct.append('<Override PartName="/xl/worksheets/sheet%d.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>' % (i + 1))
    ct.append('</Types>')

    rels = ('<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">'
            '<Relationship Id="rId1" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/officeDocument" Target="xl/workbook.xml"/>'
            '<Relationship Id="rId2" Type="http://schemas.openxmlformats.org/package/2006/relationships/metadata/core-properties" Target="docProps/core.xml"/>'
            '<Relationship Id="rId3" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/extended-properties" Target="docProps/app.xml"/>'
            '</Relationships>')

    wb = ['<?xml version="1.0" encoding="UTF-8" standalone="yes"?>',
          '<workbook xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
          'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">',
          '<bookViews><workbookView activeTab="0"/></bookViews><sheets>']
    for i, (name, _, _) in enumerate(sheets):
        wb.append('<sheet name="%s" sheetId="%d" r:id="rId%d"/>' % (x(name), i + 1, i + 1))
    wb.append('</sheets>')
    defined = [(i, name, ref) for i, (name, _, ref) in enumerate(sheets) if ref]
    if defined:
        wb.append('<definedNames>')
        for i, name, ref in defined:
            wb.append('<definedName name="_xlnm._FilterDatabase" localSheetId="%d" hidden="1">%s!%s</definedName>'
                      % (i, x(quote_sheet(name)), ref))
        wb.append('</definedNames>')
    wb.append('<calcPr calcId="191029" fullCalcOnLoad="1"/></workbook>')

    wb_rels = ['<?xml version="1.0" encoding="UTF-8" standalone="yes"?>',
               '<Relationships xmlns="http://schemas.openxmlformats.org/package/2006/relationships">']
    for i in range(len(sheets)):
        wb_rels.append('<Relationship Id="rId%d" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/worksheet" Target="worksheets/sheet%d.xml"/>' % (i + 1, i + 1))
    wb_rels.append('<Relationship Id="rId%d" Type="http://schemas.openxmlformats.org/officeDocument/2006/relationships/styles" Target="styles.xml"/>' % (len(sheets) + 1))
    wb_rels.append('</Relationships>')

    today = date.today().isoformat()
    core = ('<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
            '<cp:coreProperties xmlns:cp="http://schemas.openxmlformats.org/package/2006/metadata/core-properties" '
            'xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:dcterms="http://purl.org/dc/terms/" '
            'xmlns:xsi="http://www.w3.org/2001/XMLSchema-instance">'
            '<dc:title>VirtualKitchen Test Cases</dc:title><dc:creator>VirtualKitchen QA</dc:creator>'
            '<dcterms:created xsi:type="dcterms:W3CDTF">%sT00:00:00Z</dcterms:created>'
            '</cp:coreProperties>' % today)
    app = ('<?xml version="1.0" encoding="UTF-8" standalone="yes"?>'
           '<Properties xmlns="http://schemas.openxmlformats.org/officeDocument/2006/extended-properties">'
           '<Application>Microsoft Excel</Application></Properties>')

    with zipfile.ZipFile(path, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("[Content_Types].xml", "".join(ct).encode("utf-8"))
        z.writestr("_rels/.rels", rels.encode("utf-8"))
        z.writestr("docProps/core.xml", core.encode("utf-8"))
        z.writestr("docProps/app.xml", app.encode("utf-8"))
        z.writestr("xl/workbook.xml", "".join(wb).encode("utf-8"))
        z.writestr("xl/_rels/workbook.xml.rels", "".join(wb_rels).encode("utf-8"))
        z.writestr("xl/styles.xml", STYLES_XML.encode("utf-8"))
        for i, (_, xml, _) in enumerate(sheets):
            z.writestr("xl/worksheets/sheet%d.xml" % (i + 1), xml.encode("utf-8"))


# --------------------------------------------------------------------------
# Legend shared by both summaries
# --------------------------------------------------------------------------
LEGEND = [
    ("Status", "Not Run = not executed yet | Pass = matches Expected Result | Fail = differs (log a Bug ID) | "
               "Blocked = cannot run (env/dependency/other bug) | N/A = not applicable to this build"),
    ("Priority", "P1 = core path, must pass before release | P2 = important feature behaviour | "
                 "P3 = edge case / cosmetic"),
    ("Type", "Smoke, Functional, Negative (invalid input / error path), Regression (previously fixed bug or "
             "shared-logic risk), UI (layout/visual), Security (access control / limits), Performance"),
    ("Platform", "Web = desktop or tablet browser (> 640px wide) | Mobile = phone width (<= 640px, or phone "
                 "landscape <= 500px tall) | Both = run on each"),
    ("Test accounts", "User A = regular verified user (owns test recipes) | User B = second regular user "
                      "(for ownership / sharing checks) | Admin = account listed in VK_ADMIN_EMAILS | "
                      "New = fresh email inbox for sign-up. Keep real credentials out of this file."),
    ("Payments", "Shop checkout and recipe orders use a DEMO payment screen. Buying AI credits uses "
                 "Razorpay - run only with Razorpay TEST keys and test cards."),
    ("How to use", "Fill the yellow columns (Actual Result, Tester, Executed On, Bug ID, Remarks) and pick a "
                   "Status from the dropdown. The Summary sheet updates automatically. Filter by Priority = P1 "
                   "for a short pass."),
]


def validate(sheets_data):
    ids = set()
    for s in sheets_data:
        for row in case_rows(s):
            assert row[0] not in ids, "duplicate id " + row[0]
            ids.add(row[0])
            assert row[3] and row[6] and row[8], "missing name/steps/expected in " + row[0]
            assert row[9] in ("P1", "P2", "P3"), row[0]
            assert row[10] in TYPES, row[0] + " bad type " + row[10]
            assert row[11] in ("Web", "Mobile", "Both"), row[0]


def build(path, title, sheets_data):
    validate(sheets_data)
    names = [s["sheet"] for s in sheets_data]
    parts = [("Summary", summary_sheet_xml(title, names, LEGEND), None)]
    for s in sheets_data:
        rows = case_rows(s)
        parts.append((s["sheet"], testcase_sheet_xml(rows), "$A$1:$%s$%d" % (LAST_COL, len(rows) + 1)))
    write_workbook(path, parts)
    total = sum(len(s["cases"]) for s in sheets_data)
    print("Wrote %s (%d sheets, %d cases)" % (os.path.basename(path), len(parts), total))
    for s in sheets_data:
        print("   %-32s %4d" % (s["sheet"], len(s["cases"])))


# --------------------------------------------------------------------------
# Simple version: 6 plain columns, no colours, filters or summary
# --------------------------------------------------------------------------
SIMPLE_COLUMNS = [("S.No", 6), ("Test Case Name", 36), ("Description", 40),
                  ("Test Steps", 55), ("Expected Result", 50), ("Pass/Fail", 11)]


def simple_sheet_xml(sheet):
    out = ['<?xml version="1.0" encoding="UTF-8" standalone="yes"?>',
           '<worksheet xmlns="http://schemas.openxmlformats.org/spreadsheetml/2006/main" '
           'xmlns:r="http://schemas.openxmlformats.org/officeDocument/2006/relationships">',
           '<dimension ref="A1:F%d"/>' % (len(sheet["cases"]) + 1),
           '<sheetViews><sheetView workbookViewId="0"/></sheetViews>',
           '<sheetFormatPr defaultRowHeight="15"/><cols>']
    for i, (_, w) in enumerate(SIMPLE_COLUMNS):
        out.append('<col min="%d" max="%d" width="%d" customWidth="1"/>' % (i + 1, i + 1, w))
    out.append('</cols><sheetData><row r="1">')
    out.append("".join(cell_str(col_letter(i) + "1", h, S_PLAIN_HEADER)
                       for i, (h, _) in enumerate(SIMPLE_COLUMNS)))
    out.append('</row>')
    for n, c in enumerate(sheet["cases"], start=1):
        r = n + 1
        desc = c.get("desc") or ("Verify " + c["name"][0].lower() + c["name"][1:])
        vals = [None, c["name"], desc, numbered(c["steps"]), bulleted(c["expected"]), ""]
        cells = [cell_num("A%d" % r, n, S_BODY)]
        cells += [cell_str("%s%d" % (col_letter(i), r), v, S_BODY) for i, v in enumerate(vals) if i > 0]
        out.append('<row r="%d">%s</row>' % (r, "".join(cells)))
    out.append('</sheetData>')
    out.append('<pageMargins left="0.5" right="0.5" top="0.5" bottom="0.5" header="0.3" footer="0.3"/>')
    out.append('</worksheet>')
    return "".join(out)


def build_simple(path, sheets_data):
    validate(sheets_data)
    write_workbook(path, [(s["sheet"], simple_sheet_xml(s), None) for s in sheets_data])
    print("Wrote %s (%d sheets, %d cases)" % (
        os.path.basename(path), len(sheets_data), sum(len(s["cases"]) for s in sheets_data)))


def main():
    build_simple(os.path.join(HERE, "Simple_Smoke_Tests.xlsx"), cases_smoke.SHEETS)
    build_simple(os.path.join(HERE, "Simple_Full_Tests.xlsx"),
                 cases_a.SHEETS + cases_b.SHEETS + cases_c.SHEETS)
    build(os.path.join(HERE, "Smoke_Overview.xlsx"),
          "VirtualKitchen - Smoke / Overview Test Run", cases_smoke.SHEETS)
    build(os.path.join(HERE, "Full_Regression.xlsx"),
          "VirtualKitchen - Full Functional & Regression Test Run",
          cases_a.SHEETS + cases_b.SHEETS + cases_c.SHEETS)


if __name__ == "__main__":
    main()
