import com.android.build.api.instrumentation.*
import org.objectweb.asm.ClassVisitor
import org.objectweb.asm.MethodVisitor
import org.objectweb.asm.Opcodes

plugins {
    id("com.android.application") version "8.7.3"
    id("org.jetbrains.kotlin.android") version "2.0.21"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.21"
    id("com.google.devtools.ksp") version "2.0.21-1.0.28"
}

android {
    namespace = "app.offm"
    compileSdk = 35
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    buildToolsVersion = "35.0.0"
    defaultConfig {
        applicationId = "app.offm"
        minSdk = 26
        targetSdk = 35
        versionCode = 11
        versionName = "0.8.2"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildFeatures { compose = true }
}

dependencies {
    implementation(platform("androidx.compose:compose-bom:2024.12.01"))
    implementation("androidx.compose.material3:material3")
    implementation("androidx.compose.material:material-icons-core")
    implementation("androidx.activity:activity-compose:1.10.0")
    implementation("androidx.lifecycle:lifecycle-viewmodel-ktx:2.8.7")
    implementation("androidx.lifecycle:lifecycle-runtime-compose:2.8.7")
    implementation("androidx.media3:media3-exoplayer:1.5.1")
    implementation("androidx.media3:media3-session:1.5.1")
    implementation("androidx.room:room-runtime:2.6.1")
    implementation("androidx.room:room-ktx:2.6.1")
    ksp("androidx.room:room-compiler:2.6.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
}

// Android 11 can report an empty package for a system media key (androidx/media#3214).
// Normalize only the framework name in Media3's API 28 adapter. Keep UID and PID intact.
abstract class ControllerNameFix : AsmClassVisitorFactory<InstrumentationParameters.None> {
    override fun isInstrumentable(classData: ClassData) =
        classData.className == "androidx.media3.session.legacy.MediaSessionManager\$MediaSessionManagerImplApi28\$RemoteUserInfoImplApi28"

    override fun createClassVisitor(context: ClassContext, next: ClassVisitor): ClassVisitor =
        object : ClassVisitor(Opcodes.ASM9, next) {
            override fun visitMethod(access: Int, name: String, desc: String, signature: String?,
                                     exceptions: Array<out String>?): MethodVisitor {
                val delegate = super.visitMethod(access, name, desc, signature, exceptions)
                return object : MethodVisitor(Opcodes.ASM9, delegate) {
                    override fun visitMethodInsn(opcode: Int, owner: String, method: String,
                                                 descriptor: String, isInterface: Boolean) {
                        super.visitMethodInsn(opcode, owner, method, descriptor, isInterface)
                        if (owner == "android/media/session/MediaSessionManager\$RemoteUserInfo" &&
                            method == "getPackageName" && descriptor == "()Ljava/lang/String;") {
                            super.visitMethodInsn(Opcodes.INVOKESTATIC, "app/offm/ControllerNameKt",
                                "controllerName", "(Ljava/lang/String;)Ljava/lang/String;", false)
                        }
                    }
                }
            }
        }
}

androidComponents.onVariants { variant ->
    variant.instrumentation.transformClassesWith(ControllerNameFix::class.java, InstrumentationScope.ALL) {}
}
