"""Create a disposable SwiftUI source copy with synthetic recovered server attempts."""
from pathlib import Path
from shutil import copytree
import sys
base = Path(__file__).resolve().parent.parent
target = Path(sys.argv[1])
copytree(base / 'Jianzhang', target)
source = target / "Pages.swift"
fixture = '''
        for kind in ["entry","fragment"] {
            let title = kind=="fragment" ? "待核对片段":"待核对经历"
            let rec=Record(kind:kind,title:title,body:title)
            let pending=Draft(record:rec,revision:2,hadFiles:true,uncertain:true)
            if let json=try? Packet.draft(pending).body,
               let packet=try? JSONDecoder().decode(Value.self,from:json) {
                var restored=packet.draftModel()
                restored.id=pending.id;restored.status="NEW"
                s.drafts.append(restored)
            }
        }
'''
original=source.read_text()
anchor='        s.latest="sail"'
assert original.count(anchor)==1
source.write_text(original.replace(anchor,fixture+anchor))
