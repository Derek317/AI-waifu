# Builds the Irodori voice program for the app: app\src\main\jniLibs\arm64-v8a\libirodori.so
# It is a program, not a library. The name lets Android unpack it next to the libraries, the only folder an app may start programs from.
# Needs git and the Android SDK's NDK and CMake.
param(
    [string] $Source = "$PSScriptRoot\build\irodori-cpu",
    [string] $Sdk = $env:ANDROID_HOME
)
$ErrorActionPreference = 'Stop'
$PSNativeCommandUseErrorActionPreference = $true

$commit = 'a267361ba28a1818af61fbda2ac97ae3b61b7707' # 0.2.1
if (-not (Test-Path $Source)) {
    git clone --no-checkout https://github.com/nyosegawa/irodori-cpu.git $Source
    git -C $Source checkout $commit
}
if ((git -C $Source rev-parse HEAD) -ne $commit) { throw "$Source is not at $commit" }

$cmake = "$Sdk\cmake\3.22.1\bin"
$ndk = "$Sdk\ndk\27.2.12479018"
$out = "$PSScriptRoot\build\android"
# The program is shipped: no folder names of the PC it was built on.
$map = "-ffile-prefix-map=`"$($Source.Replace('\', '/'))`"=irodori"
# The project is told to link as C, so C++ and its library are named here.
& "$cmake\cmake.exe" -G Ninja -S $Source -B $out "-DCMAKE_MAKE_PROGRAM=$cmake\ninja.exe" -DCMAKE_BUILD_TYPE=Release `
    "-DCMAKE_TOOLCHAIN_FILE=$ndk/build/cmake/android.toolchain.cmake" -DANDROID_ABI=arm64-v8a -DANDROID_PLATFORM=android-29 `
    -DANDROID_STL=c++_static -DIRODORI_STATIC_RUNTIME=OFF "-DCMAKE_CXX_FLAGS=$map" "-DCMAKE_C_FLAGS=$map" `
    '-DCMAKE_EXE_LINKER_FLAGS=--driver-mode=g++ -static-libstdc++ -Wl,-z,max-page-size=16384 -Wl,-s'
& "$cmake\cmake.exe" --build $out --target irodori-cpu

$result = "$PSScriptRoot\..\..\app\src\main\jniLibs\arm64-v8a\libirodori.so"
Copy-Item "$out\irodori-cpu" $result -Force
Get-Item $result | Select-Object Name, Length
