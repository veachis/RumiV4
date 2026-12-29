package gg.vape.mapping;

import gg.vape.mapping.MappingClassBytecodeResolver;
import gg.vape.runtime.ClassBytecodeCache;
import java.io.ByteArrayInputStream;
import java.util.HashMap;
import java.util.Map;
import javassist.ByteArrayClassPath;
import javassist.ClassPool;
import javassist.CtClass;
import javassist.NotFoundException;
import javassist.bytecode.Descriptor;

public class BytecodeClassPool
extends ClassPool {
    private final MappingClassBytecodeResolver W;
    private final Map<String, CtClass> bakedClasses = new HashMap<String, CtClass>();

    private static Exception a(Exception exception) {
        return exception;
    }

    @Override
    public CtClass get(String string) throws NotFoundException {
        CtClass bakedClass = this.bakedClass(string);
        if (bakedClass != null) {
            return bakedClass;
        }
        try {
            return super.get(string);
        }
        catch (NotFoundException notFoundException) {
            if (this.N(string)) {
                return super.get(string);
            }
            throw notFoundException;
        }
    }

    public BytecodeClassPool(MappingClassBytecodeResolver mappingClassBytecodeResolver) {
        super(true);
        this.W = mappingClassBytecodeResolver;
    }

    @Override
    public CtClass getOrNull(String string) {
        CtClass bakedClass = this.bakedClass(string);
        if (bakedClass != null) {
            return bakedClass;
        }
        CtClass ctClass = super.getOrNull(string);
        if (ctClass == null && this.N(string)) {
            ctClass = super.getOrNull(string);
        }
        return ctClass;
    }

    /**
     * Lunar Client registers a loader class path that serves the pre-remap
     * (Searge named) bytecode under the MCP class name, which makes Javassist
     * reject the class. The baked class archive holds the runtime form, so it
     * is consulted first for game classes.
     */
    private CtClass bakedClass(String string) {
        String className = BytecodeClassPool.stripArrayPrefix(string);
        if (className == null) {
            return null;
        }
        CtClass cached = this.bakedClasses.get(className);
        if (cached != null) {
            return cached;
        }
        byte[] bytecode = ClassBytecodeCache.getBakedClassBytecode(className);
        if (bytecode == null) {
            return null;
        }
        try {
            CtClass ctClass = this.makeClass(new ByteArrayInputStream(bytecode));
            this.bakedClasses.put(className, ctClass);
            return ctClass;
        }
        catch (Exception exception) {
            return null;
        }
    }

    private static String stripArrayPrefix(String string) {
        if (string == null) {
            return null;
        }
        String className = string;
        if (className.startsWith("[")) {
            className = Descriptor.toClassName(className);
        }
        while (className.endsWith("[]")) {
            className = className.substring(0, className.length() - 2);
        }
        return className;
    }

    private boolean N(String string) {
        String className = BytecodeClassPool.stripArrayPrefix(string);
        if (className == null) {
            return false;
        }
        byte[] byArray = this.W.y(className);
        if (byArray != null) {
            this.insertClassPath(new ByteArrayClassPath(className, byArray));
            return true;
        }
        return false;
    }
}
