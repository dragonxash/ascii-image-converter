package androidx.annotation

/** AndroidX 注解的桌面占位实现（仅用于标注，无运行时语义）。 */
@Target(
    AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY,
    AnnotationTarget.TYPE, AnnotationTarget.FUNCTION
)
@Retention(AnnotationRetention.BINARY)
annotation class ColorInt

@Target(AnnotationTarget.VALUE_PARAMETER, AnnotationTarget.FIELD, AnnotationTarget.PROPERTY, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.BINARY)
annotation class StringRes

@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.TYPE)
@Retention(AnnotationRetention.BINARY)
annotation class WorkerThread
