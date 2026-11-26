# Run all tests from the repository root: the JUnit tests and every main-method test.
# Same as ./mvnw test (Windows: mvnw.cmd test).
import os
import subprocess
import sys
wrapper = 'mvnw.cmd' if os.name == 'nt' else './mvnw'
sys.exit(subprocess.run([wrapper, 'test'], shell=os.name == 'nt').returncode)
