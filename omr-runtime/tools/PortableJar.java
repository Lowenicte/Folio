// SPDX-License-Identifier: AGPL-3.0-or-later
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import org.objectweb.asm.*;
import org.objectweb.asm.commons.*;
import org.objectweb.asm.tree.*;

/** Relocates platform references, without rewriting recognition instructions.
 * args: output.jar jdk17/java.desktop.jmod engine.jar ImageJ.jar adapter.jar */
public final class PortableJar {
    static final Map<String,byte[]> entries=new TreeMap<>();
    static final Set<String> jdkTypes=Set.of("java/awt/Color","java/awt/Paint","java/awt/PaintContext",
        "java/awt/Transparency","java/awt/BasicStroke","java/awt/Stroke","java/awt/RenderingHints","sun/awt/SunHints",
        "java/awt/font/FontRenderContext","java/awt/font/TextAttribute","java/awt/FontFormatException",
        "java/awt/AWTException","java/awt/AWTError","java/awt/HeadlessException","java/awt/IllegalComponentStateException",
        "java/awt/font/GlyphVector","java/awt/font/GlyphMetrics","java/awt/font/GlyphJustificationInfo",
        "java/awt/font/LineMetrics","java/awt/font/TextHitInfo",
        "java/awt/AlphaComposite","java/awt/Composite","java/awt/CompositeContext",
        "java/awt/Graphics","java/awt/Graphics2D","java/awt/image/ImageProducer","java/awt/image/ImageConsumer");
    public static void main(String[] args) throws Exception {
        try(var zip=new ZipFile(args[1])) {
            for(var e:Collections.list(zip.entries())) {
                if(!e.getName().startsWith("classes/")||!e.getName().endsWith(".class"))continue;
                String name=e.getName().substring(8,e.getName().length()-6);
                if(jdkTypes.contains(name.split("\\$")[0]))entries.put(name+".class",zip.getInputStream(e).readAllBytes());
            }
        }
        for(int i=2;i<args.length;i++)try(var zip=new ZipFile(args[i])) {
            for(var e:Collections.list(zip.entries()))
                if(!e.isDirectory()&&!e.getName().startsWith("META-INF/")&&!e.getName().equals("module-info.class"))
                    entries.put(e.getName(),zip.getInputStream(e).readAllBytes());
        }
        Remapper names=new Remapper(Opcodes.ASM9) {
            @Override public String map(String name) {
                if(name.startsWith("java/awt/"))return "org/folio/omr/j2d/"+name.substring(9);
                if(name.startsWith("sun/awt/"))return "org/folio/omr/j2d/internal/"+name.substring(8);
                return name;
            }
        };
        Path output=Path.of(args[0]);Files.createDirectories(output.getParent());
        try(var out=new ZipOutputStream(Files.newOutputStream(output))) {
            for(var e:entries.entrySet()) {
                String key=e.getKey();byte[] bytes=e.getValue();
                if(key.endsWith(".class")) {
                    var reader=new ClassReader(bytes);
                    if(reader.getClassName().equals("org/audiveris/omr/ui/symbol/ShapeSymbol")) {
                        // Recognition uses symbol geometry; Swing icon painting is desktop UI only.
                        var node=new ClassNode();reader.accept(node,0);
                        node.interfaces.remove("javax/swing/Icon");
                        node.methods.removeIf(m->m.name.equals("paintIcon"));
                        var cleaned=new ClassWriter(0);node.accept(cleaned);reader=new ClassReader(cleaned.toByteArray());
                    }
                    if(reader.getClassName().equals("org/audiveris/omr/run/RunTable")) {
                        var node=new ClassNode();reader.accept(node,0);
                        for(var m:node.methods)if(m.name.equals("getBufferedImage")&&m.desc.equals("()Ljava/awt/image/BufferedImage;")) {
                            m.instructions.clear();m.tryCatchBlocks.clear();if(m.localVariables!=null)m.localVariables.clear();
                            m.instructions.add(new VarInsnNode(Opcodes.ALOAD,0));
                            m.instructions.add(new MethodInsnNode(Opcodes.INVOKESTATIC,"org/folio/omr/runtime/PixelImageAdapters","fromRuns","(Lorg/audiveris/omr/run/RunTable;)Ljava/awt/image/BufferedImage;",false));
                            m.instructions.add(new InsnNode(Opcodes.ARETURN));m.maxStack=1;m.maxLocals=1;
                        }
                        var cleaned=new ClassWriter(0);node.accept(cleaned);reader=new ClassReader(cleaned.toByteArray());
                    }
                    if(reader.getClassName().equals("org/audiveris/omr/sheet/Versions")) {
                        // Original OMR version/data migration logic stays; desktop update UI is absent.
                        var node=new ClassNode();reader.accept(node,0);
                        node.methods.removeIf(m->!Set.of("<init>","<clinit>","check","getUpgrades").contains(m.name));
                        var cleaned=new ClassWriter(0);node.accept(cleaned);reader=new ClassReader(cleaned.toByteArray());
                    }
                    if(reader.getClassName().equals("org/audiveris/omr/ui/util/UIUtil")) {
                        // Keep the original data/default-size methods, removing desktop windows.
                        // Unexpected callers of a removed UI operation fail linkage explicitly.
                        var node=new ClassNode();reader.accept(node,0);
                        Set<String> keep=Set.of("<clinit>","<init>","getGlobalFontRatio","adjustedSize",
                            "defaultFontName","defaultMonospacedFontName","getDefaultFontSize",
                            "getMinGlobalFontRatio","getMaxGlobalFontRatio","setGlobalFontRatio","complementaryColor");
                        node.methods.removeIf(m->!keep.contains(m.name));
                        node.fields.removeIf(f->f.name.equals("toolBorder")||f.name.equals("closeWindow"));
                        for(var method:node.methods)if(method.name.equals("<clinit>")) {
                            boolean remove=false;
                            for(var instruction:method.instructions.toArray()) {
                                if(instruction instanceof TypeInsnNode t && t.getOpcode()==Opcodes.NEW && t.desc.equals("org/audiveris/omr/ui/util/UIUtil$1"))remove=true;
                                if(remove)method.instructions.remove(instruction);
                                if(instruction instanceof FieldInsnNode f && f.name.equals("closeWindow"))remove=false;
                            }
                        }
                        var cleaned=new ClassWriter(0);node.accept(cleaned);reader=new ClassReader(cleaned.toByteArray());
                    }
                    final String className=reader.getClassName();var writer=new ClassWriter(0);
                    // Color's only desktop startup dependency registers native drawing fields.
                    // Headless analysis uses its unchanged RGB value arithmetic.
                    ClassVisitor relocation=new ClassRemapper(writer,names);
                    ClassVisitor visitor=new ClassVisitor(Opcodes.ASM9,relocation) {
                        @Override public MethodVisitor visitMethod(int access,String name,String descriptor,String signature,String[] exceptions) {
                            MethodVisitor next=super.visitMethod(access,name,descriptor,signature,exceptions);
                            if(!className.equals("java/awt/Color")||!name.equals("<clinit>"))return next;
                            return new MethodVisitor(Opcodes.ASM9,next) {
                                @Override public void visitMethodInsn(int opcode,String owner,String method,String desc,boolean itf) {
                                    if(owner.equals("java/awt/Toolkit")&&method.equals("loadLibraries"))return;
                                    super.visitMethodInsn(opcode,owner,method,desc,itf);
                                }
                            };
                        }
                    };
                    reader.accept(visitor,0);bytes=writer.toByteArray();key=names.map(reader.getClassName())+".class";
                }
                out.putNextEntry(new ZipEntry(key));out.write(bytes);out.closeEntry();
            }
        }
        System.out.println("Portable jar: "+output+" ("+entries.size()+" entries)");
    }
}
