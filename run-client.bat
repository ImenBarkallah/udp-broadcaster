@echo off
echo Demarrage du client UDP Chat...
java -cp "lib/*;bin" --module-path lib --add-modules javafx.controls,javafx.fxml p.UDPChatClient
pause


