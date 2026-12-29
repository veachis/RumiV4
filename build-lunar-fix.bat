@echo off
setlocal enabledelayedexpansion

echo =====================================================================
echo  VAPE421 - LUNAR FIX BUILD PIPELINE
echo  (source -> payload jar -> native dll, all in one)
echo =====================================================================

set "JDK=C:\Users\zzz\tools\jdk17\jdk-17.0.21+9"
set "TOOLS=C:\Users\zzz\tools"
set "SRC=C:\Users\zzz\Desktop\VapeV4.21-main source code"
set "VS=C:\Program Files\Microsoft Visual Studio\18\Community"
set "CMAKE=%VS%\Common7\IDE\CommonExtensions\Microsoft\CMake\CMake\bin\cmake.exe"
set "NINJA=%VS%\Common7\IDE\CommonExtensions\Microsoft\CMake\Ninja"
set "PAYLOAD=%SRC%\build\libs\vape421-product-recovery-4.21-recovered-injection.jar"
set "BUILDDIR=%SRC%\build\native-fixed"

if not exist "%JDK%\bin\javac.exe" ( echo JDK-MISSING & exit /b 1 )

echo.
echo [1/5] compile the recovered tree to Java 8 bytecode
"%JDK%\bin\javac.exe" --release 8 -nowarn -encoding UTF-8 -cp "%TOOLS%\libs\*" -d "%TOOLS%\out8" @"%TOOLS%\sources.txt"
if errorlevel 1 ( echo COMPILE-FAILED & exit /b 2 )
echo COMPILE-OK

echo.
echo [2/5] stage resources
robocopy "%SRC%\src\main\resources" "%TOOLS%\build\stage" /E /NFL /NDL /NJH /NJS /NC /NS >nul
if errorlevel 8 ( echo STAGE-FAILED & exit /b 3 )
echo STAGE-OK

echo.
echo [3/5] build the payload jar (shaded javassist + asm + deps)
"%JDK%\bin\java.exe" -cp "%TOOLS%\build\classes;%TOOLS%\libs\*" BuildPayload ^
  "%TOOLS%\out8" "%TOOLS%\build\stage" "%PAYLOAD%" ^
  "%TOOLS%\libs\javassist-3.29.2-GA.jar:relocate" ^
  "%TOOLS%\libs\asm-9.7.1.jar:relocate" ^
  "%TOOLS%\libs\asm-commons-9.7.1.jar:relocate" ^
  "%TOOLS%\libs\asm-tree-9.7.1.jar:relocate" ^
  "%TOOLS%\libs\asm-analysis-9.7.1.jar:relocate" ^
  "%TOOLS%\libs\asm-util-9.7.1.jar:relocate" ^
  "%TOOLS%\libs\gson-2.10.1.jar" ^
  "%TOOLS%\libs\guava-17.0.jar" ^
  "%TOOLS%\libs\netty-all-4.0.23.Final.jar" ^
  "%TOOLS%\libs\commons-io-2.4.jar" ^
  "%TOOLS%\libs\annotations-24.1.0.jar" ^
  "%TOOLS%\libs\lwjgl-2.9.3.jar" ^
  "%TOOLS%\libs\lwjgl_util-2.9.3.jar"
if errorlevel 1 ( echo PAYLOAD-FAILED & exit /b 4 )
for %%F in ("%PAYLOAD%") do @echo PAYLOAD: %%~zF bytes

echo.
echo [4/5] build the native dll with the payload embedded
call "%VS%\VC\Auxiliary\Build\vcvars64.bat" >nul
if errorlevel 1 ( echo VCVARS-FAILED & exit /b 5 )
set "PATH=%NINJA%;%PATH%"
"%CMAKE%" -S "%SRC%\native" -B "%BUILDDIR%" -G Ninja ^
  -DCMAKE_BUILD_TYPE=Release ^
  -DCMAKE_MAKE_PROGRAM="%NINJA%\ninja.exe" ^
  -DVAPE421_JAVA_HOME="%JDK%" ^
  -DVAPE421_PRODUCT_JAR="%PAYLOAD%" >nul
if errorlevel 1 ( echo CONFIGURE-FAILED & exit /b 6 )
"%CMAKE%" --build "%BUILDDIR%"
if errorlevel 1 ( echo BUILD-FAILED & exit /b 7 )

echo.
echo [5/5] artifacts
for %%F in ("%BUILDDIR%\dist\Vape421Native.dll") do @echo DLL: %%~zF bytes  %%~tF
for %%F in ("%BUILDDIR%\dist\Vape421Injector.exe") do @echo EXE: %%~zF bytes  %%~tF

echo.
echo ==== copy to Desktop ====
copy /y "%BUILDDIR%\dist\Vape421Native.dll" "C:\Users\zzz\Desktop\Vape421Native.dll" >nul
copy /y "%BUILDDIR%\dist\Vape421Injector.exe" "C:\Users\zzz\Desktop\Vape421Injector.exe" >nul
echo DESKTOP-UPDATED
echo.
echo BUILD-PIPELINE-OK
exit /b 0
