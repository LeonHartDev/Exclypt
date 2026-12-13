"""Expose actionable Gradle errors in Checks when full log downloads are unavailable."""
import sys
import xml.etree.ElementTree as ET
from pathlib import Path


def annotations(text):
    lines = text.splitlines()
    selected = set()
    for index, line in enumerate(lines):
        if ('* What went wrong:' in line or 'FAILURE: Build failed' in line
                or ' error:' in line or ' Error:' in line or line.startswith('e: ')):
            selected.update(range(max(0, index - 1), min(len(lines), index + 20)))
    if not selected:
        selected.update(range(max(0, len(lines) - 40), len(lines)))
    excerpt = [lines[index] for index in sorted(selected)][:120]
    for start in range(0, len(excerpt), 20):
        message = '\n'.join(excerpt[start:start + 20])[:12000]
        message = message.replace('%', '%25').replace('\r', '%0D').replace('\n', '%0A')
        yield f'::error title=Gradle failure details::{message}'


if __name__ == '__main__':
    report = Path('app/build/reports/lint-results-debug.xml')
    if report.exists():
        for issue in ET.parse(report).getroot().findall('issue'):
            if issue.get('severity') not in ('Error', 'Fatal'):
                continue
            location = issue.find('location')
            where = '' if location is None else f"{location.get('file')}:{location.get('line', '1')}: "
            message = f"{where}{issue.get('id')}: {issue.get('message')}"
            for annotation in annotations(message):
                print(annotation)
    for annotation in annotations(Path(sys.argv[1]).read_text(errors='replace')):
        print(annotation)
