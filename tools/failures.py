"""Prints failed Gradle tests briefly: python3 tools/failures.py [lines per test]"""
import re,glob,html,sys
n=int(sys.argv[1]) if len(sys.argv)>1 else 12
for f in glob.glob('*/build/test-results/test*/*.xml'):
    for m in re.finditer(r'testcase name="([^"]+)"[^>]*>\s*<failure message="([^"]*)"',open(f).read()):
        print('##',m[1])
        for l in html.unescape(m[2]).replace('org.opentest4j.AssertionFailedError: ','').split('\n')[:n]: print('  ',re.sub(r'Problem\(what=|, blame=\w+, fix=.*','',l)[:260])
