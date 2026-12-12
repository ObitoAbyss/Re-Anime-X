package uy.kohesive.injekt.api

import uy.kohesive.injekt.Injekt
import java.lang.reflect.ParameterizedType
import java.lang.reflect.Type

abstract class TypeReference<T> protected constructor() {
    open val type: Type
        get() {
            val superClass = javaClass.genericSuperclass
            if (superClass is ParameterizedType) {
                return superClass.actualTypeArguments[0]
            }
            return Any::class.java
        }
}

abstract class FullTypeReference<T> protected constructor() : TypeReference<T>()

interface InjektFactory {
    fun <T : Any> getInstance(forType: Type): T
}

interface InjektRegistrar : InjektFactory {
    fun <T : Any> addSingleton(forType: TypeReference<T>, singleInstance: T)
    fun <T : Any> addSingleton(forType: Class<T>, singleInstance: T)
    fun <T : Any> addSingletonFactory(forType: TypeReference<T>, factoryCalledOnce: () -> T)
}

open class InjektScope(private val registrar: InjektRegistrar) : InjektRegistrar by registrar

inline fun <reified T : Any> InjektFactory.get(): T = getInstance(T::class.java)
inline fun <reified T : Any> InjektFactory.get(key: Any): T = getInstance(T::class.java)
inline fun <reified T : Any> InjektScope.addSingleton(instance: T) = addSingleton(T::class.java, instance)
inline fun <reified T : Any> injectLazy(): Lazy<T> = lazy { Injekt.getInstance(T::class.java) }
