#!/usr/bin/env python3
"""Navigation comparison mockups. Rendering + layout checks live in
render_mockups.py (single source of truth); this just runs it."""
import runpy, os
runpy.run_path(os.path.join(os.path.dirname(os.path.abspath(__file__)),
                            "render_mockups.py"), run_name="__main__")
