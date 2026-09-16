"""Relocate OpenJDK's pure Java geometry; keep the original numerical implementations.
Usage: python port_java2d.py <JDK directory> <Audiveris source java directory>
No rasterizer, font renderer, window system, or native implementation is copied.
"""
from pathlib import Path
import hashlib,json,re,shutil,sys,zipfile

core=Path(__file__).resolve().parents[1]
jdk=Path(sys.argv[1]);audiveris=Path(sys.argv[2])
manifest=[]
with zipfile.ZipFile(jdk/'lib/src.zip') as archive:
    names=[n for n in archive.namelist() if n.startswith('java.desktop/java/awt/geom/') or n.startswith('java.desktop/sun/awt/geom/')]
    names += ['java.desktop/java/awt/'+x+'.java' for x in ['Shape','Rectangle','Point','Dimension','Polygon']]
    for name in names:
        if not name.endswith('.java'):continue
        raw=archive.read(name);text=raw.decode('utf-8')
        text=text.replace('sun.awt.geom','org.folio.omr.j2d.internal').replace('java.awt.geom','org.folio.omr.j2d.geom').replace('java.awt','org.folio.omr.j2d')
        text=re.sub(r'^import java.beans.(?:Transient|ConstructorProperties);\n','',text,flags=re.M)
        text=re.sub(r'\s*@Transient\s*\n','\n',text)
        text=re.sub(r'\s*@ConstructorProperties\([^)]*\)\s*\n','\n',text)
        if name.endswith('/Dimension.java'):
            start=text.index('    private static native void initIDs();')
            end=text.index('\n    /**',start)
            text=text[:start]+'    // Native AWT field registration omitted: geometry runs without a window toolkit.\n'+text[end:]
        package=re.search(r'package ([\w.]+);',text).group(1)
        target=core/'src/main/java'/package.replace('.','/')/Path(name).name
        target.parent.mkdir(parents=True,exist_ok=True)
        text='// Folio 2026-09-15: namespace relocation; JavaBeans annotations and Dimension native field registration omitted.\n'+text
        target.write_text(text,encoding='utf-8')
        manifest.append(dict(file=target.relative_to(core).as_posix(),source=name,originalSha256=hashlib.sha256(raw).hexdigest(),modifiedSha256=hashlib.sha256(target.read_bytes()).hexdigest()))
for name in ['GeoPath','NaturalSpline']:
    origin=audiveris/f'org/audiveris/omr/math/{name}.java';raw=origin.read_bytes();text=origin.read_text(encoding='utf-8')
    text=text.replace('package org.audiveris.omr.math;','package org.folio.omr.ported;')
    text=text.replace('java.awt.geom','org.folio.omr.j2d.geom').replace('java.awt','org.folio.omr.j2d')
    if name=='NaturalSpline':
        # The only removed method is the desktop debug drawing adapter. All spline math retained.
        start=text.index('    public void render (');end=text.index('\n    //------//\n    // xAtY',start)
        text=text[:start]+text[end:]
        text=text.replace('import org.folio.omr.j2d.Color;\n','').replace('import org.folio.omr.j2d.Graphics2D;\n','')
    text='// Folio 2026-09-15: relocated geometry; NaturalSpline desktop render method removed. Numerical code retained.\n'+text
    target=core/f'src/main/java/org/folio/omr/ported/{name}.java';target.write_text(text,encoding='utf-8')
    manifest.append(dict(file=target.relative_to(core).as_posix(),source=f'https://github.com/Audiveris/audiveris/blob/5.11.0/app/src/main/java/org/audiveris/omr/math/{name}.java',originalSha256=hashlib.sha256(raw).hexdigest(),modifiedSha256=hashlib.sha256(target.read_bytes()).hexdigest()))
(core/'JAVA2D-UPSTREAM.json').write_text(json.dumps(dict(jdk=jdk.name,files=manifest),indent=2),encoding='utf-8')
for name in ['LICENSE','ASSEMBLY_EXCEPTION','ADDITIONAL_LICENSE_INFO']:
    shutil.copy2(jdk/'legal/java.desktop'/name,core/'licenses'/('OpenJDK-'+name+'.txt'))
print('Ported',len(manifest),'source files')
