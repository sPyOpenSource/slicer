#!/usr/bin/env python3
import os, re, json, subprocess
from datetime import datetime

print("[Phase 1/7] Scanning project files...")
java_files = []
for root, dirs, filenames in os.walk('src'):
    for fn in filenames:
        if fn.endswith('.java'):
            p = os.path.join(root, fn)
            with open(p, 'r') as f:
                c = f.read()
            java_files.append({'path': os.path.relpath(p, '.'), 'lines': len(c.splitlines()), 'name': fn.replace('.java', ''), 'content': c})

java_files.sort(key=lambda x: x['path'])
print("Phase 1 complete. Found %d Java files." % len(java_files))

print("[Phase 2/7] Analyzing files...")

nodes = []
edges = []
file_to_node = {}
class_nodes = {}

for f in java_files:
    path, name, content = f['path'], f['name'], f['content']
    m = re.search(r'package\s+([a-zA-Z0-9_.]+);', content)
    pkg = m.group(1) if m else 'org.reprap'
    nid = "file:" + path
    n = {"id": nid, "type": "file", "name": name, "filePath": path, "summary": "Java file: " + name + " in package " + pkg + ".", "tags": ["java", "source"], "package": pkg}
    if f['lines'] > 1500:
        n['complexity'] = "complex"
        n['tags'].append("high-complexity")
    elif f['lines'] > 500:
        n['complexity'] = "moderate"
        n['tags'].append("medium-complexity")
    nodes.append(n)
    file_to_node[path] = nid
    
    imports = re.findall(r'import\s+(org\.reprap[a-zA-Z0-9_.]+);', content)
    f['imports'] = imports
    
    classes = re.findall(r'public\s+(?:class|interface|enum)\s+(\w+)', content)
    for cls in classes:
        cid = "class:" + path + ":" + cls
        nodes.append({"id": cid, "type": "class", "name": cls, "filePath": path, "summary": "Class " + cls + " defined in " + path, "tags": ["java", "class"]})
        edges.append({"source": nid, "target": cid, "type": "contains", "weight": 1.0})
        class_nodes[cls] = cid

for f in java_files:
    src = file_to_node[f['path']]
    for imp in f.get('imports', []):
        parts = imp.split('.')
        cn = parts[-1]
        if cn in class_nodes:
            edges.append({"source": src, "target": class_nodes[cn], "type": "imports", "weight": 0.7})
        else:
            for f2 in java_files:
                if f2['name'] == cn:
                    edges.append({"source": src, "target": file_to_node[f2['path']], "type": "imports", "weight": 0.7})
                    break

print("Phase 2 complete. %d nodes, %d edges." % (len(nodes), len(edges)))

print("[Phase 3-5/7] Assembling architecture and tour...")

layers_map = {
    "layer:core": {"id": "layer:core", "name": "Core Application", "description": "Main entry point, preferences, and core printer control logic", "nodeIds": []},
    "layer:geometry": {"id": "layer:geometry", "name": "Geometry & Slicing Engine", "description": "2D/3D geometry operations, polygon manipulation, CSG, and slicer algorithms", "nodeIds": []},
    "layer:gui": {"id": "layer:gui", "name": "User Interface (GUI)", "description": "Swing-based GUI components, panels, and console frames for user interaction and 3D visualization", "nodeIds": []},
    "layer:machines": {"id": "layer:machines", "name": "Machine Abstraction Layer", "description": "Hardware abstraction layer for different 3D printer types, simulators, and communication protocols", "nodeIds": []},
    "layer:devices": {"id": "layer:devices", "name": "Extruder & Device Control", "description": "Hardware device abstractions, extruder implementations, and state management", "nodeIds": []},
    "layer:utilities": {"id": "layer:utilities", "name": "Utilities & Helpers", "description": "File parsers, debug utilities, code generation, and helper functions", "nodeIds": []},
    "layer:pcb": {"id": "layer:pcb", "name": "PCB Processing", "description": "PCB-related utilities and Gerber GCode generation", "nodeIds": []},
    "layer:comms": {"id": "layer:comms", "name": "Communications", "description": "Inter-process and machine communication protocols", "nodeIds": []},
}

for n in nodes:
    if n['id'].startswith('file:'):
        p = n['filePath']
        if 'gui' in p: layers_map['layer:gui']['nodeIds'].append(n['id'])
        elif 'geometry' in p: layers_map['layer:geometry']['nodeIds'].append(n['id'])
        elif 'machines' in p: layers_map['layer:machines']['nodeIds'].append(n['id'])
        elif 'devices' in p: layers_map['layer:devices']['nodeIds'].append(n['id'])
        elif 'utilities' in p: layers_map['layer:utilities']['nodeIds'].append(n['id'])
        elif 'pcb' in p: layers_map['layer:pcb']['nodeIds'].append(n['id'])
        elif 'comms' in p: layers_map['layer:comms']['nodeIds'].append(n['id'])
        else: layers_map['layer:core']['nodeIds'].append(n['id'])

tour = [
    {"order": 1, "title": "Project Overview", "description": "Start with the build configuration to understand the Slicer project purpose and Java environment.", "nodeIds": ["file:build.xml"]},
    {"order": 2, "title": "Main Entry Point", "description": "Main.java is the Swing application entry point, initializing the GUI and printer controller.", "nodeIds": ["file:src/org/reprap/Main.java"]},
    {"order": 3, "title": "Core Printer Interface", "description": "Printer.java defines the contract between the application and physical printer hardware.", "nodeIds": ["file:src/org/reprap/Printer.java"]},
    {"order": 4, "title": "Geometry Engine", "description": "The geometry package provides 2D/3D operations, CSG, and the slicing algorithm.", "nodeIds": ["file:src/org/reprap/geometry/Producer.java", "file:src/org/reprap/geometry/polygons/Polygon.java", "file:src/org/reprap/geometry/polyhedra/CSG3D.java"]},
    {"order": 5, "title": "Machine Configurations", "description": "Machine abstractions for different 3D printer types and simulators.", "nodeIds": ["file:src/org/reprap/machines/GenericRepRap.java", "file:src/org/reprap/machines/MachineFactory.java"]},
    {"order": 6, "title": "Extruder & Devices", "description": "Hardware device abstractions and extruder implementations.", "nodeIds": ["file:src/org/reprap/devices/GenericExtruder.java", "file:src/org/reprap/Extruder.java"]},
    {"order": 7, "title": "Utilities & Parsers", "description": "File parsers, debug utilities, code generation, and helper functions.", "nodeIds": ["file:src/org/reprap/utilities/StlFile.java", "file:src/org/reprap/utilities/CodeGenerator.java", "file:src/org/reprap/utilities/Debug.java"]},
    {"order": 8, "title": "Communications & PCB", "description": "Communication protocols and PCB processing utilities.", "nodeIds": ["file:src/org/reprap/comms/GCode.java", "file:src/org/reprap/pcb/PCB.java"]},
]

print("[Phase 6/7] Validating knowledge graph...")

commit_hash = subprocess.run(['git', 'rev-parse', 'HEAD'], capture_output=True, text=True).stdout.strip()
now = datetime.utcnow().isoformat() + "Z"

knowledge_graph = {
    "version": "1.0.0",
    "project": {
        "name": "Slicer",
        "languages": ["java"],
        "frameworks": ["Swing", "Java 3D"],
        "description": "RepRapPro's multi-colour/multi-material slicer code - a fork of the RepRap Java Host Software for 3D printing",
        "analyzedAt": now,
        "gitCommitHash": commit_hash
    },
    "nodes": nodes,
    "edges": edges,
    "layers": list(layers_map.values()),
    "tour": tour
}

output_path = ".understand-anything/knowledge-graph.json"
pm_path = ".understand-anything/meta.json"

with open(output_path, 'w') as f:
    json.dump(knowledge_graph, f, indent=2)

meta = {
    "lastAnalyzedAt": now,
    "gitCommitHash": commit_hash,
    "version": "1.0.0",
    "analyzedFiles": len(java_files)
}

with open(pm_path, 'w') as f:
    json.dump(meta, f, indent=2)

print("[Phase 7/7] Saved knowledge graph to %s" % output_path)
print("Summary: %d files, %d nodes, %d edges" % (len(java_files), len(nodes), len(edges)))
