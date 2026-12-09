import argparse
import glob
import os
import sys
import xml.etree.ElementTree as ET


def _extract_failure_summary(testcase):
    for tag in ("failure", "error"):
        node = testcase.find(tag)
        if node is not None:
            msg = (node.attrib.get("message") or "").strip()
            body_lines = [line.strip() for line in (node.text or "").splitlines() if line.strip()]
            first_line = body_lines[0] if body_lines else ""
            detail = msg or first_line or node.attrib.get("type", tag)
            if len(detail) > 260:
                detail = detail[:257] + "..."
            return detail.replace("|", "\\|").replace("\n", " ")
    return None


def _append_summary(summary_path, markdown_text):
    if summary_path:
        with open(summary_path, "a", encoding="utf-8") as out:
            out.write(markdown_text)


def parse_and_report(
    results_dir="app/build/test-results/testDebugUnitTest",
    html_dir="app/build/reports/tests/testDebugUnitTest",
    test_outcome=None,
    summary_path=None,
):
    if test_outcome is None:
        test_outcome = os.environ.get("TEST_STEP_OUTCOME", "").strip().lower()
    if summary_path is None:
        summary_path = os.environ.get("GITHUB_STEP_SUMMARY")

    xml_pattern = os.path.join(results_dir, "*.xml")
    xml_files = sorted(glob.glob(xml_pattern))
    html_index = os.path.join(html_dir, "index.html")
    has_html_report = os.path.isfile(html_index)

    total_tests = 0
    total_failures = 0
    total_errors = 0
    total_skipped = 0
    total_time = 0.0
    parse_errors = 0
    suite_details = []
    failed_cases = []

    for file_path in xml_files:
        try:
            tree = ET.parse(file_path)
            root = tree.getroot()
            t = int(root.attrib.get("tests", 0))
            f = int(root.attrib.get("failures", 0))
            e = int(root.attrib.get("errors", 0))
            s = int(root.attrib.get("skipped", 0))
            tm = float(root.attrib.get("time", 0.0))
            raw_name = root.attrib.get("name", os.path.basename(file_path))
            short_name = raw_name.split(".")[-1]

            total_tests += t
            total_failures += f
            total_errors += e
            total_skipped += s
            total_time += tm

            for tc in root.findall("testcase"):
                failure_detail = _extract_failure_summary(tc)
                if failure_detail is not None:
                    tc_name = tc.attrib.get("name", "unknown")
                    failed_cases.append((short_name, tc_name, failure_detail))

            passed_in_suite = max(0, t - f - e - s)
            if t == 0:
                status = "⚠️ بدون تست"
            elif f == 0 and e == 0:
                status = "✅ پاس شد"
            else:
                status = "❌ خطا"
            suite_details.append(
                f"| `{short_name}` | {t} | {passed_in_suite} | {f + e} | {s} | {tm:.2f}s | {status} |"
            )
        except Exception as err:
            parse_errors += 1
            file_name = os.path.basename(file_path)
            print(f"Error parsing {file_path}: {err}", file=sys.stderr)
            failed_cases.append((file_name, "<xml-parse>", str(err).replace("|", "\\|")))

    executed_tests = max(0, total_tests - total_skipped)
    success_count = max(0, total_tests - total_failures - total_errors - total_skipped)
    failed_count = total_failures + total_errors
    success_rate = (success_count / executed_tests * 100.0) if executed_tests > 0 else 0.0

    # Strict failure conditions: 0 XML files or 0 executed tests must NEVER look green
    no_tests_executed = (len(xml_files) == 0 or total_tests == 0 or executed_tests == 0)
    pre_test_gradle_failure = (no_tests_executed and test_outcome == "failure")

    if pre_test_gradle_failure:
        headline = "تست‌ها اجرا نشدند (Gradle پیش از اجرای آزمون‌ها متوقف شد)"
        print(f"ERROR: {headline} | XML files: {len(xml_files)}, HTML report: {has_html_report}")
    elif no_tests_executed:
        headline = "هیچ آزمونی اجرا نشد (تعداد آزمون‌های اجراشده صفر است)"
        print(f"ERROR: {headline} | XML files: {len(xml_files)}, Total: {total_tests}, Skipped: {total_skipped}")
    elif parse_errors > 0:
        headline = f"خطا در خواندن {parse_errors} فایل گزارش تست XML"
        print(f"ERROR: {headline}")
    elif failed_count > 0:
        headline = f"{failed_count} آزمون با شکست مواجه شد"
        print(f"Unit Tests: {success_count}/{total_tests} passed, {failed_count} failed, {total_skipped} skipped ({total_time:.2f}s)")
    elif test_outcome == "failure":
        headline = "مرحله اجرای Gradle با خطا متوقف شد"
        print(f"Unit Tests: {success_count}/{total_tests} passed, {failed_count} failed, {total_skipped} skipped ({total_time:.2f}s) [Gradle step failed]")
    else:
        headline = "تمام آزمون‌های واحد با موفقیت اجرا و پاس شدند"
        print(f"Unit Tests: {success_count}/{total_tests} passed, {total_skipped} skipped ({total_time:.2f}s)")

    if failed_cases:
        print("Failed test cases:")
        for suite_name, case_name, detail in failed_cases:
            print(f" - {suite_name} > {case_name}: {detail}")

    summary_lines = ["## 🧪 نتایج پویا و خودکار تست‌های واحد (Unit Tests Summary)\n\n"]
    if no_tests_executed:
        summary_lines.append(f"> ❌ **{headline}**\n\n")
        summary_lines.append(f"- **وضعیت فایل‌های XML:** `{len(xml_files)}` فایل یافت شد (`{results_dir}`)\n")
        summary_lines.append(f"- **گزارش HTML:** `{'موجود' if has_html_report else 'تولید نشده'}` (`{html_dir}`)\n")
        summary_lines.append(f"- **تست‌های کشف‌شده:** `{total_tests}` مورد (اجراشده: `{executed_tests}`، ردشده: `{total_skipped}`)\n\n")
    else:
        summary_lines.append(f"- **وضعیت کلی:** {headline}\n")
        summary_lines.append(f"- **کل آزمون‌ها:** `{total_tests}` مورد (اجراشده: `{executed_tests}`)\n")
        summary_lines.append(f"- **موفق (Passed):** `{success_count}` مورد ({success_rate:.1f}%)\n")
        summary_lines.append(f"- **ناموفق (Failed):** `{failed_count}` مورد\n")
        summary_lines.append(f"- **نادیده‌گرفته‌شده (Skipped):** `{total_skipped}` مورد\n")
        summary_lines.append(f"- **زمان کل اجرا:** `{total_time:.2f}` ثانیه\n")
        summary_lines.append(f"- **گزارش HTML:** `{'موجود در Artifact' if has_html_report else 'تولید نشده'}`\n\n")

        if failed_cases:
            summary_lines.append("### ❌ جزئیات تست‌های ناموفق\n\n")
            for suite_name, case_name, detail in failed_cases:
                summary_lines.append(f"- **`{suite_name}.{case_name}`**: `{detail}`\n")
            summary_lines.append("\n")

        summary_lines.append("| کلاس آزمون (Test Suite) | کل تست‌ها | موفق | ناموفق | ردشده | مدت‌زمان | وضعیت |\n")
        summary_lines.append("|---|:---:|:---:|:---:|:---:|:---:|:---:|\n")
        for row in suite_details:
            summary_lines.append(row + "\n")
        summary_lines.append("\n")

    _append_summary(summary_path, "".join(summary_lines))

    has_error = no_tests_executed or parse_errors > 0 or failed_count > 0 or test_outcome == "failure"
    return 1 if has_error else 0


def main(argv=None):
    parser = argparse.ArgumentParser(description="Parse JUnit XML test results and write GitHub Step Summary.")
    parser.add_argument(
        "results_dir",
        nargs="?",
        default="app/build/test-results/testDebugUnitTest",
        help="Path to JUnit XML directory",
    )
    parser.add_argument(
        "--html-dir",
        default="app/build/reports/tests/testDebugUnitTest",
        help="Path to Gradle HTML test report directory",
    )
    parser.add_argument(
        "--test-outcome",
        default=None,
        help="Outcome of the preceding Gradle test step (success/failure/cancelled)",
    )
    args = parser.parse_args(argv)
    return parse_and_report(
        results_dir=args.results_dir,
        html_dir=args.html_dir,
        test_outcome=args.test_outcome,
    )


if __name__ == "__main__":
    sys.exit(main())
