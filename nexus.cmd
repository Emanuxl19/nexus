@echo off
rem Runs the NEXUS CLI from the project folder: nexus analyze app.jar --out reports
rem Java 21 is taken from NEXUS_JAVA_HOME, then from a JDK 21 under %USERPROFILE%\.jdks, then from the PATH.
setlocal
set "NEXUS_JAR=%~dp0target\nexus.jar"
for %%F in ("%~dp0target\nexus-*.jar") do set "NEXUS_JAR=%%F"
if not exist "%NEXUS_JAR%" (
    echo nexus: %NEXUS_JAR% not found. Build it first with: mvnw.cmd -B -ntp clean verify 1>&2
    exit /b 1
)
set "NEXUS_JAVA=java"
for /d %%D in ("%USERPROFILE%\.jdks\*21*") do if exist "%%D\bin\java.exe" set "NEXUS_JAVA=%%D\bin\java.exe"
if defined NEXUS_JAVA_HOME set "NEXUS_JAVA=%NEXUS_JAVA_HOME%\bin\java.exe"
"%NEXUS_JAVA%" -jar "%NEXUS_JAR%" %*
exit /b %ERRORLEVEL%
