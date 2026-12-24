@echo off
setlocal
title Minha TV - instalar na Samsung
cd /d "%~dp0"
set "PERFIL=minhatv"
set "TZ=C:\tizen-studio"
if not exist "%TZ%\tools\sdb.exe" set "TZ=%USERPROFILE%\tizen-studio"
if not exist "%TZ%\tools\sdb.exe" goto semcli
if not exist "MinhaTV\config.xml" goto sempasta

set "IP=%~1"
if "%IP%"=="" set /p "IP=IP da TV (ex.: 192.168.0.20): "
if "%IP%"=="" goto semtv

echo.
echo [1/4] Conectando na TV %IP%...
"%TZ%\tools\sdb.exe" connect %IP%
"%TZ%\tools\sdb.exe" devices | findstr /C:"%IP%:26101" | findstr /C:"device" >nul
if errorlevel 1 goto semtv

echo.
echo [2/4] Procurando o certificado "%PERFIL%"...
findstr /C:"name=\"%PERFIL%\"" "%TZ%-data\profile\profiles.xml" >nul 2>nul
if errorlevel 1 goto semcert

echo.
echo [3/4] Assinando o app...
if exist "MinhaTV\Minha TV.wgt" del "MinhaTV\Minha TV.wgt"
call "%TZ%\tools\ide\bin\tizen.bat" package -t wgt -s %PERFIL% -- MinhaTV
if not exist "MinhaTV\Minha TV.wgt" goto semwgt
move /y "MinhaTV\Minha TV.wgt" MinhaTV.wgt >nul

echo.
echo [4/4] Instalando e abrindo na TV...
call "%TZ%\tools\ide\bin\tizen.bat" install -s %IP%:26101 --name MinhaTV.wgt -- "%CD%" >instalar.log 2>&1
type instalar.log
findstr /I /C:"Failed to install" instalar.log >nul
if not errorlevel 1 goto recusou
call "%TZ%\tools\ide\bin\tizen.bat" run -s %IP%:26101 -p MinhaTV001.MinhaTV
echo.
echo Terminou. Se a TV nao abriu o app, copie as mensagens acima.
goto fim

:semcli
echo Nao achei o Tizen CLI. Instale o web-cli_Tizen_Studio_6.1_windows-64.exe de:
echo https://download.tizen.org/sdk/Installer/tizen-studio_6.1/
goto fim

:sempasta
echo Nao achei a pasta MinhaTV ao lado deste arquivo. Extraia o .zip inteiro antes.
goto fim

:semtv
echo.
echo A TV nao conectou. Confira se ela esta ligada, na mesma rede, com o
echo Developer mode ligado e o IP deste PC, e se foi reiniciada depois disso.
goto fim

:semcert
echo Falta o certificado. Instalando a extensao, se ainda nao houver...
if not exist "%TZ%\tools\certificate-manager" "%TZ%\package-manager\package-manager-cli.exe" install --accept-license Certificate-Manager,cert-add-on
echo.
echo Agora abra o Certificate Manager pelo menu Iniciar e clique em + / Samsung / TV.
echo Use o nome %PERFIL%, entre na conta Samsung e inclua o DUID da TV.
echo Depois rode este arquivo de novo.
goto fim

:recusou
echo.
echo A TV recusou. Perguntando o motivo...
"%TZ%\tools\sdb.exe" -s %IP%:26101 push MinhaTV.wgt /home/owner/share/tmp/sdk_tools/tmp/MinhaTV.wgt
"%TZ%\tools\sdb.exe" -s %IP%:26101 shell 0 vd_appinstall MinhaTV001.MinhaTV /home/owner/share/tmp/sdk_tools/tmp/MinhaTV.wgt
echo.
echo Copie as mensagens acima, a partir de [4/4].
goto fim

:semwgt
echo Nao consegui assinar. Copie as mensagens acima.

:fim
echo.
pause
