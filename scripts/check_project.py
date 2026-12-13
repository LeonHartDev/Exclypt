"""Offline structural checks; intentionally does not claim to compile Android."""
from pathlib import Path
import xml.etree.ElementTree as ET
from zipfile import ZipFile

root = Path(__file__).resolve().parent.parent
for path in (root / 'app/src/main').rglob('*.xml'):
    document = ET.parse(path)
    android = '{http://schemas.android.com/apk/res/android}'
    for element in document.iter('LinearLayout'):
        if element.get(android + 'id'):
            assert element.get(android + 'orientation') in ('horizontal', 'vertical'), f'{path}: dynamic layout requires explicit orientation'
with ZipFile(root / 'gradle/wrapper/gradle-wrapper.jar') as wrapper:
    assert 'org/gradle/wrapper/GradleWrapperMain.class' in wrapper.namelist()
for name in ['gradlew', 'gradlew.bat', 'app/build.gradle', 'supabase/migrations/202612120001_synora.sql']:
    assert (root / name).stat().st_size > 0, name
manifest = (root / 'app/src/main/AndroidManifest.xml').read_text()
assert 'android:allowBackup="false"' in manifest
assert 'android:usesCleartextTraffic="false"' in manifest
sql = (root / 'supabase/migrations/202612120001_synora.sql').read_text()
for table in ['profiles', 'conversations', 'conversation_members', 'messages', 'device_tokens']:
    assert f'alter table public.{table} enable row level security' in sql
chart = (root / 'app/src/main/assets/chart/index.html').read_text()
assert '.setData(' not in chart and 'Math.random' not in chart
print('PASS: XML, Gradle wrapper archive, required files, baseline configuration checks.')
print('NOT RUN: Android compilation/lint, emulator tests, SQL/RLS integration tests.')
