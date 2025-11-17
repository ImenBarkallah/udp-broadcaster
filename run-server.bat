@echo off
echo Demarrage du serveur UDP Chat...
java -cp "lib/*;bin" --module-path lib --add-modules javafx.controls,javafx.fxml p.UDPChatServer
pause


