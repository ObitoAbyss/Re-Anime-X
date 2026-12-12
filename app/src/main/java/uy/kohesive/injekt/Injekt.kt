package uy.kohesive.injekt

import uy.kohesive.injekt.api.InjektRegistrar
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.api.TypeReference
import java.lang.reflect.Type
import java.util.concurrent.ConcurrentHashMap

private object InjektRegistry : InjektRegistrar {
    private val singletons = ConcurrentHashMap<Type, Any>()
    private val factories = ConcurrentHashMap<Type, () -> Any>()

    override fun <T : Any> addSingleton(forType: TypeReference<T>, singleInstance: T) {
        val resolved = forType.type
        val key: Type = if (resolved == Any::class.java) singleInstance.javaClass else resolved
        singletons[key] = singleInstance
    }

    override fun <T : Any> addSingleton(forType: Class<T>, singleInstance: T) {
        singletons[forType] = singleInstance
    }

    override fun <T : Any> addSingletonFactory(forType: TypeReference<T>, factoryCalledOnce: () -> T) {
        factories[forType.type] = factoryCalledOnce
    }

    @Suppress("UNCHECKED_CAST")
    override fun <T : Any> getInstance(forType: Type): T {
        singletons[forType]?.let { return it as T }
        val factory = factories[forType]
        if (factory != null) {
            val created = factory()
            singletons[forType] = created
            return created as T
        }
        if (forType is Class<*>) {
            singletons.entries.firstOrNull { (k, _) -> k is Class<*> && forType.isAssignableFrom(k) }?.let {
                return it.value as T
            }
            singletons.values.firstOrNull { forType.isInstance(it) }?.let {
                return it as T
            }
        }
        throw IllegalStateException("No Injekt binding registered for $forType")
    }
}

val Injekt: InjektScope = InjektScope(InjektRegistry)

inline fun <reified T : Any> injectLazy(): Lazy<T> = lazy { Injekt.getInstance(T::class.java) }
