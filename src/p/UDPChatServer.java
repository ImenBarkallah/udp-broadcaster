package p;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;
import javafx.scene.text.FontWeight;
import javafx.stage.Stage;
import javafx.util.Callback;

import java.io.File;
import java.net.*;
import java.net.BindException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

public class UDPChatServer extends Application {
    private TextArea textArea;
    private ListView<ClientInfo> clientsList;
    private DatagramSocket socket;
    private final int PORT = 5000;
    private final Map<SocketAddress, ClientInfo> clients = new ConcurrentHashMap<>();
    private Stage primaryStage;
    private Button startButton, stopButton, themeToggle, clearButton;
    private Label statusLabel, clientsCountLabel;
    private Circle statusIndicator;
    private boolean isDarkMode = false;
    private boolean isRunning = false;
    private AtomicBoolean serverRunning = new AtomicBoolean(false);
    private Thread serverThread;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        
        BorderPane root = new BorderPane();
        root.getStyleClass().add("root");

        // En-tête avec contrôles
        VBox headerBox = new VBox(10);
        headerBox.getStyleClass().add("header");
        headerBox.setPadding(new Insets(15, 20, 15, 20));
        
        HBox topHeader = new HBox(15);
        topHeader.setAlignment(Pos.CENTER_LEFT);
        
        statusIndicator = new Circle(8);
        statusIndicator.setFill(Color.web("#f44336"));
        statusIndicator.getStyleClass().add("status-indicator");
        
        statusLabel = new Label("Serveur arrêté");
        statusLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 16));
        statusLabel.setTextFill(Color.WHITE);
        
        HBox leftHeader = new HBox(10);
        leftHeader.setAlignment(Pos.CENTER_LEFT);
        leftHeader.getChildren().addAll(statusIndicator, statusLabel);
        
        HBox rightHeader = new HBox(10);
        rightHeader.setAlignment(Pos.CENTER_RIGHT);
        HBox.setHgrow(rightHeader, Priority.ALWAYS);
        
        themeToggle = new Button("◐");
        themeToggle.setTooltip(new Tooltip("Changer le thème"));
        themeToggle.getStyleClass().add("theme-toggle");
        themeToggle.setPrefSize(35, 35);
        themeToggle.setFont(Font.font(16));
        themeToggle.setOnAction(e -> toggleTheme());
        
        rightHeader.getChildren().add(themeToggle);
        topHeader.getChildren().addAll(leftHeader, rightHeader);
        
        // Contrôles du serveur
        HBox controlsBox = new HBox(10);
        controlsBox.setAlignment(Pos.CENTER_LEFT);
        
        startButton = new Button("▶ Démarrer");
        startButton.getStyleClass().add("control-button");
        startButton.setPrefWidth(130);
        startButton.setPrefHeight(38);
        startButton.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
        startButton.setOnAction(e -> startServer());
        
        stopButton = new Button("■ Arrêter");
        stopButton.getStyleClass().add("control-button-stop");
        stopButton.setPrefWidth(130);
        stopButton.setPrefHeight(38);
        stopButton.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
        stopButton.setDisable(true);
        stopButton.setOnAction(e -> stopServer());
        
        clientsCountLabel = new Label("Clients: 0");
        clientsCountLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 14));
        clientsCountLabel.setTextFill(Color.WHITE);
        
        HBox.setHgrow(clientsCountLabel, Priority.ALWAYS);
        controlsBox.getChildren().addAll(startButton, stopButton, clientsCountLabel);
        
        headerBox.getChildren().addAll(topHeader, controlsBox);
        root.setTop(headerBox);

        // Zone principale avec logs et liste des clients
        HBox mainContent = new HBox(15);
        mainContent.setPadding(new Insets(15));

        // Zone de logs
        VBox logsBox = new VBox(10);
        logsBox.setPrefWidth(650);
        
        HBox logsHeader = new HBox(10);
        logsHeader.setAlignment(Pos.CENTER_LEFT);
        
        Label logsLabel = new Label("Logs du serveur");
        logsLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 14));
        logsLabel.getStyleClass().add("section-label");
        
        HBox.setHgrow(logsLabel, Priority.ALWAYS);
        
        clearButton = new Button("🗑 Effacer");
        clearButton.getStyleClass().add("clear-button");
        clearButton.setPrefWidth(100);
        clearButton.setPrefHeight(30);
        clearButton.setFont(Font.font("Segoe UI", 11));
        clearButton.setOnAction(e -> clearLogs());
        
        logsHeader.getChildren().addAll(logsLabel, clearButton);
        
        textArea = new TextArea();
        textArea.setEditable(false);
        textArea.setFont(Font.font("Consolas", 12));
        textArea.getStyleClass().add("log-area");
        textArea.setWrapText(true);
        
        logsBox.getChildren().addAll(logsHeader, textArea);
        HBox.setHgrow(textArea, Priority.ALWAYS);
        VBox.setVgrow(textArea, Priority.ALWAYS);

        // Liste des clients
        VBox clientsBox = new VBox(10);
        clientsBox.setPrefWidth(250);
        
        Label clientsLabel = new Label("Clients connectés");
        clientsLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 14));
        clientsLabel.getStyleClass().add("section-label");
        
        clientsList = new ListView<>();
        clientsList.getStyleClass().add("clients-list");
        clientsList.setPrefHeight(400);
        
        // Cellule personnalisée pour afficher les informations du client
        clientsList.setCellFactory(new Callback<ListView<ClientInfo>, ListCell<ClientInfo>>() {
            @Override
            public ListCell<ClientInfo> call(ListView<ClientInfo> param) {
                return new ListCell<ClientInfo>() {
                    @Override
                    protected void updateItem(ClientInfo client, boolean empty) {
                        super.updateItem(client, empty);
                        if (empty || client == null) {
                            setGraphic(null);
                            setText(null);
                        } else {
                            VBox cellBox = new VBox(5);
                            cellBox.setPadding(new Insets(10, 12, 10, 12));
                            
                            HBox topBox = new HBox(8);
                            topBox.setAlignment(Pos.CENTER_LEFT);
                            
                            Label iconLabel = new Label("👤");
                            iconLabel.setFont(Font.font(16));
                            
                            VBox infoBox = new VBox(3);
                            
                            Label nameLabel = new Label(client.getUsername());
                            nameLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
                            nameLabel.getStyleClass().add("client-name");
                            
                            Label timeLabel = new Label("🕐 " + client.getFormattedTime());
                            timeLabel.setFont(Font.font("Segoe UI", 10));
                            timeLabel.getStyleClass().add("client-time");
                            
                            Label dateLabel = new Label("📅 " + client.getFormattedDate());
                            dateLabel.setFont(Font.font("Segoe UI", 9));
                            dateLabel.getStyleClass().add("client-date");
                            
                            infoBox.getChildren().addAll(nameLabel, timeLabel, dateLabel);
                            topBox.getChildren().addAll(iconLabel, infoBox);
                            
                            cellBox.getChildren().add(topBox);
                            setGraphic(cellBox);
                            setText(null);
                        }
                    }
                };
            }
        });
        
        clientsBox.getChildren().addAll(clientsLabel, clientsList);
        VBox.setVgrow(clientsList, Priority.ALWAYS);

        mainContent.getChildren().addAll(logsBox, clientsBox);
        HBox.setHgrow(logsBox, Priority.ALWAYS);
        root.setCenter(mainContent);

        Scene scene = new Scene(root, 1000, 700);
        loadCSS(scene);
        stage.setTitle("Serveur UDP Chat - Contrôle");
        stage.setScene(scene);
        stage.setMinWidth(800);
        stage.setMinHeight(500);
        stage.setOnCloseRequest(e -> {
            if (isRunning) {
                stopServer();
            }
        });
        stage.show();
    }

    private void toggleTheme() {
        isDarkMode = !isDarkMode;
        themeToggle.setText(isDarkMode ? "◑" : "◐");
        primaryStage.getScene().getRoot().getStyleClass().removeAll("light-theme", "dark-theme");
        primaryStage.getScene().getRoot().getStyleClass().add(isDarkMode ? "dark-theme" : "light-theme");
        loadCSS(primaryStage.getScene());
    }

    private void startServer() {
        if (isRunning) {
            append("⚠ Le serveur est déjà en cours d'exécution.");
            return;
        }
        
        // Fermer le socket précédent s'il existe
        if (socket != null && !socket.isClosed()) {
            try {
                socket.close();
            } catch (Exception e) {
                // Ignorer
            }
        }
        
        serverThread = new Thread(() -> {
            try {
                // Vérifier si le port est déjà utilisé
                try (DatagramSocket testSocket = new DatagramSocket(PORT)) {
                    testSocket.close();
                } catch (BindException e) {
                    Platform.runLater(() -> {
                        append("✗ Erreur: Le port " + PORT + " est déjà utilisé.");
                        append("→ Astuce: Fermez les autres instances du serveur ou changez le port.");
                        updateServerStatus(false);
                        startButton.setDisable(false);
                        stopButton.setDisable(true);
                    });
                    return;
                }
                
                socket = new DatagramSocket(PORT);
                serverRunning.set(true);
                Platform.runLater(() -> {
                    isRunning = true;
                    updateServerStatus(true);
                    startButton.setDisable(true);
                    stopButton.setDisable(false);
                });
                
                append("✓ Serveur démarré sur le port " + PORT);
                append("→ En attente de connexions...");

                byte[] buffer = new byte[65507];

                while (serverRunning.get()) {
                    try {
                        DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                        socket.receive(packet);
                        String message = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);
                        SocketAddress clientAddr = packet.getSocketAddress();

                        if (message.startsWith("CONNECT:")) {
                            String username = message.substring(8).trim();
                            ClientInfo clientInfo = new ClientInfo(username, clientAddr);
                            clients.put(clientAddr, clientInfo);
                            append("[+] " + username + " s'est connecté depuis " + clientAddr + " à " + clientInfo.getFormattedTime());
                            updateClientList();
                            String clientNames = clients.values().stream()
                                .map(ClientInfo::getUsername)
                                .reduce((a, b) -> a + "," + b)
                                .orElse("");
                            broadcast("LIST:" + clientNames, null);
                            broadcast("[+] " + username + " a rejoint le chat !", null);
                        } else if (message.startsWith("PING:")) {
                            // Répondre au ping pour confirmer la connexion
                            String username = message.substring(5).trim();
                            ClientInfo clientInfo = clients.get(clientAddr);
                            if (clientInfo == null) {
                                // Si le client n'est pas dans la liste, le reconnecter
                                clientInfo = new ClientInfo(username, clientAddr);
                                clients.put(clientAddr, clientInfo);
                                updateClientList();
                                String clientNames = clients.values().stream()
                                    .map(ClientInfo::getUsername)
                                    .reduce((a, b) -> a + "," + b)
                                    .orElse("");
                                sendToClient(clientAddr, "LIST:" + clientNames);
                            }
                            // Envoyer une réponse pour confirmer la connexion
                            sendToClient(clientAddr, "PONG");
                        } else if (message.startsWith("PRIVATE:")) {
                            String[] parts = message.split(":", 3);
                            if (parts.length == 3) {
                                String destName = parts[1];
                                String payload = parts[2];
                                ClientInfo senderInfo = clients.get(clientAddr);
                                String senderName = senderInfo != null ? senderInfo.getUsername() : "Inconnu";
                                SocketAddress destAddr = null;
                                for (Map.Entry<SocketAddress, ClientInfo> entry : clients.entrySet()) {
                                    if (entry.getValue().getUsername().equals(destName)) {
                                        destAddr = entry.getKey();
                                        break;
                                    }
                                }
                                if (destAddr != null) {
                                    sendToClient(destAddr, "PRIVATE:" + senderName + ":" + payload);
                                    append("[PRIVE] " + senderName + " -> " + destName);
                                } else {
                                    sendToClient(clientAddr, "Serveur: Utilisateur '" + destName + "' non trouvé.");
                                }
                            }
                        } else {
                            if (message.startsWith("IMAGE:") || message.startsWith("AUDIO:") || message.startsWith("AUDIO_FRAG:") || message.startsWith("FILE:") || message.startsWith("BIGFILE:")) {
                                broadcast(message, clientAddr);
                                ClientInfo senderInfo = clients.get(clientAddr);
                                String senderName = senderInfo != null ? senderInfo.getUsername() : "Inconnu";
                                String fileType = "Fichier";
                                if (message.startsWith("IMAGE:")) fileType = "Image";
                                else if (message.startsWith("AUDIO:") || message.startsWith("AUDIO_FRAG:")) fileType = "Message vocal";
                                else if (message.startsWith("BIGFILE:")) fileType = "Fichier volumineux";
                                
                                append("[FILE] " + fileType + " envoyé par " + senderName);
                            } else {
                                ClientInfo senderInfo = clients.get(clientAddr);
                                String senderName = senderInfo != null ? senderInfo.getUsername() : "Inconnu";
                                String display = senderName + " : " + message;
                                append("[MSG] " + display);
                                broadcast(display, clientAddr);
                            }
                        }
                    } catch (SocketException e) {
                        if (serverRunning.get()) {
                            append("✗ Erreur socket: " + e.getMessage());
                        }
                        break;
                    }
                }

            } catch (BindException e) {
                Platform.runLater(() -> {
                    append("✗ Erreur: Le port " + PORT + " est déjà utilisé.");
                    append("→ Astuce: Fermez les autres instances du serveur.");
                    isRunning = false;
                    updateServerStatus(false);
                    startButton.setDisable(false);
                    stopButton.setDisable(true);
                });
            } catch (Exception e) {
                append("✗ Erreur serveur : " + e.getMessage());
                e.printStackTrace();
                Platform.runLater(() -> {
                    isRunning = false;
                    updateServerStatus(false);
                    startButton.setDisable(false);
                    stopButton.setDisable(true);
                });
            }
        });
        
        serverThread.start();
    }

    private void stopServer() {
        if (!isRunning) return;
        
        // Notifier tous les clients que le serveur s'arrête
        broadcast("SERVER_STOPPED:Le serveur a été arrêté par l'administrateur.", null);
        
        serverRunning.set(false);
        isRunning = false;
        
        if (socket != null && !socket.isClosed()) {
            socket.close();
        }
        
        append("■ Serveur arrêté");
        append("→ Statistiques: " + clients.size() + " client(s) déconnecté(s)");
        append("→ Tous les clients ont été notifiés de l'arrêt");
        
        clients.clear();
        updateClientList();
        updateServerStatus(false);
        
        startButton.setDisable(false);
        stopButton.setDisable(true);
    }
    
    private void clearLogs() {
        Platform.runLater(() -> {
            textArea.clear();
            append("→ Logs effacés");
        });
    }

    private void updateServerStatus(boolean running) {
        Platform.runLater(() -> {
            if (running) {
                statusIndicator.setFill(Color.web("#4CAF50"));
                statusLabel.setText("Serveur en ligne - Port " + PORT);
            } else {
                statusIndicator.setFill(Color.web("#f44336"));
                statusLabel.setText("Serveur arrêté");
            }
            updateClientsCount();
        });
    }

    private void updateClientsCount() {
        Platform.runLater(() -> {
            int count = clients.size();
            clientsCountLabel.setText("Clients connectés: " + count);
        });
    }

    private void broadcast(String message, SocketAddress exclude) {
        try {
            if (socket == null || socket.isClosed()) return;
            byte[] data = message.getBytes(StandardCharsets.UTF_8);
            for (SocketAddress addr : clients.keySet()) {
                if (addr.equals(exclude)) continue;
                InetSocketAddress inet = (InetSocketAddress) addr;
                DatagramPacket packet = new DatagramPacket(data, data.length, inet.getAddress(), inet.getPort());
                socket.send(packet);
            }
        } catch (Exception e) {
            append("Erreur broadcast : " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void sendToClient(SocketAddress addr, String message) {
        try {
            if (socket == null || socket.isClosed()) return;
            byte[] data = message.getBytes(StandardCharsets.UTF_8);
            InetSocketAddress inet = (InetSocketAddress) addr;
            DatagramPacket packet = new DatagramPacket(data, data.length, inet.getAddress(), inet.getPort());
            socket.send(packet);
        } catch (Exception e) {
            append("Erreur envoi privé : " + e.getMessage());
            e.printStackTrace();
        }
    }

    private void updateClientList() {
        Platform.runLater(() -> {
            clientsList.getItems().clear();
            for (ClientInfo client : clients.values()) {
                clientsList.getItems().add(client);
            }
            updateClientsCount();
        });
    }

    private void append(String s) {
        Platform.runLater(() -> {
            textArea.appendText(s + "\n");
            textArea.setScrollTop(Double.MAX_VALUE);
        });
    }

    private void loadCSS(Scene scene) {
        try {
            java.net.URL cssUrl = getClass().getResource("/styles.css");
            if (cssUrl == null) {
                File cssFile = new File("bin/styles.css");
                if (!cssFile.exists()) {
                    cssFile = new File("src/styles.css");
                }
                if (cssFile.exists()) {
                    cssUrl = cssFile.toURI().toURL();
                }
            }
            if (cssUrl != null) {
                scene.getStylesheets().clear();
                scene.getStylesheets().add(cssUrl.toExternalForm());
            }
        } catch (Exception e) {
            System.err.println("CSS file not found: " + e.getMessage());
        }
    }

    public static void main(String[] args) {
        launch(args);
    }
}
