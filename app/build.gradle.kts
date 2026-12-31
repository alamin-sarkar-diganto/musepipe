
import java.io.File
plugins{id("com.android.application");id("org.jetbrains.kotlin.android");id("org.jetbrains.kotlin.plugin.compose")}
val signingDir=File(rootDir,"../lite-agent/signing")
val keystoreFile=File(signingDir,"lite-agent.p12")
val pw=File(signingDir,"keystore-password.txt").takeIf{it.exists()}?.readText()?.trim().orEmpty()
android{namespace="com.musepipe.app";compileSdk=36
defaultConfig{applicationId="com.musepipe.app";minSdk=26;targetSdk=36;versionCode=9;versionName="0.5.6-speed"}
signingConfigs{create("owner"){if(keystoreFile.exists()){storeFile=keystoreFile;storePassword=pw;keyAlias="lite-agent";keyPassword=pw;storeType="PKCS12"}}}
buildTypes{debug{if(keystoreFile.exists())signingConfig=signingConfigs.getByName("owner")}
release{isMinifyEnabled=false;if(keystoreFile.exists())signingConfig=signingConfigs.getByName("owner")}}
compileOptions{sourceCompatibility=JavaVersion.VERSION_17;targetCompatibility=JavaVersion.VERSION_17}
kotlinOptions{jvmTarget="17"};buildFeatures{compose=true}}
dependencies{implementation("androidx.activity:activity-compose:1.11.0")
implementation(platform("androidx.compose:compose-bom:2025.10.01"))
implementation("androidx.compose.ui:ui");implementation("androidx.compose.ui:ui-graphics")
implementation("androidx.compose.material3:material3")
implementation("androidx.compose.foundation:foundation")
implementation("androidx.compose.animation:animation")
implementation("androidx.compose.ui:ui-tooling-preview")
implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.9.4")
implementation("androidx.lifecycle:lifecycle-runtime-compose:2.9.4")
testImplementation("junit:junit:4.13.2")
testImplementation("org.json:json:20240303")}
