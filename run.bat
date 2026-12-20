@echo off
chcp 65001 >nul
setlocal

if "%DB_URL%"=="" set "DB_URL=jdbc:postgresql://localhost:5432/games_sub_db"
if "%DB_USER%"=="" set "DB_USER=postgres"
if "%DB_PASS%"=="" set "DB_PASS=postgres"

if not exist "out" mkdir "out"

echo ========================================================================
echo   GAME SUBSCRIPTIONS SERVICE 
echo ========================================================================

echo.
echo [1/3] Запуск процедурной реализации (Python)...
where py >nul 2>nul
if not errorlevel 1 (
    py python\scripts.py
) else (
    python python\scripts.py
)
if errorlevel 1 (
    echo [ERROR] Ошибка при выполнении Python-скрипта.
    pause
    exit /b 1
)

echo.
echo [2/3] Компиляция ООП-реализации (Java)...
if not exist "lib\*.jar" (
    echo [WARN] В папке lib\ нет JDBC-драйвера PostgreSQL. Компиляция без него.
    javac -encoding UTF-8 -d out java\*.java
) else (
    echo [INFO] Подключен JDBC-драйвер из lib\...
    javac -encoding UTF-8 -cp "lib\*" -d out java\*.java
)
if errorlevel 1 (
    echo [ERROR] Ошибка компиляции Java.
    pause
    exit /b 1
)

echo.
echo [3/3] Запуск интерактивного меню (Java)...
if not exist "lib\*.jar" (
    java -cp "out" App
) else (
    java -cp "out;lib\*" App
)
if errorlevel 1 (
    echo [ERROR] Ошибка при выполнении App.
    pause
    exit /b 1
)

echo.
echo ========================================================================
echo   ГОТОВО
echo ========================================================================
pause
endlocal