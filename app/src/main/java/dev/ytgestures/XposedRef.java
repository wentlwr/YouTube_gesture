package dev.ytgestures;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

/** Resolve only the exact instance members expected by the optional player integration. */
final class XposedRef {
    private XposedRef() { }

    static Method method(Class<?> type, String name, Class<?> result, Class<?>... args)
            throws NoSuchMethodException {
        Method method = type.getDeclaredMethod(name, args);
        if (method.getReturnType() != result || Modifier.isStatic(method.getModifiers())
                || Modifier.isAbstract(method.getModifiers())) throw new NoSuchMethodException(name);
        method.setAccessible(true);
        return method;
    }

    static Field field(Class<?> type, String name) throws NoSuchFieldException {
        for (Class<?> current = type; current != null; current = current.getSuperclass()) {
            try {
                Field field = current.getDeclaredField(name);
                if (Modifier.isStatic(field.getModifiers())) break;
                field.setAccessible(true);
                return field;
            } catch (NoSuchFieldException ignored) { }
        }
        throw new NoSuchFieldException(name);
    }

    static Object get(Object owner, String name) throws ReflectiveOperationException {
        return owner == null ? null : field(owner.getClass(), name).get(owner);
    }

    static Method command(Object target, String name) throws NoSuchMethodException {
        for (Class<?> type = target.getClass(); type != null; type = type.getSuperclass()) {
            try { return method(type, name, void.class); }
            catch (NoSuchMethodException ignored) { }
        }
        throw new NoSuchMethodException(name);
    }
}
