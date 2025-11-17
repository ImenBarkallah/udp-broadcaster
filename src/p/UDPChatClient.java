package p;

import javafx.application.Application;
import javafx.application.Platform;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Scene;
import javafx.scene.control.*;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.*;
import javafx.scene.paint.Color;
import javafx.scene.shape.Circle;
import javafx.scene.text.Font;
import javafx.scene.text.FontPosture;
import javafx.scene.text.FontWeight;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import javafx.stage.StageStyle;

import javax.imageio.ImageIO;
import javax.sound.sampled.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;

public class UDPChatClient extends Application {

    private VBox chatContainer;
    private ScrollPane chatScroll;
    private TextField textField;
    private Button sendButton, attachButton, themeToggle, voiceButton, clearButton;
    private ComboBox<String> recipientsBox;
    private DatagramSocket socket;
    private InetAddress serverAddress;
    private final int serverPort = 5000;
    private String username;
    private static final int MAX_UDP_PACKET = 65507;
    private static final int FRAGMENT_SIZE = 60000; // Taille de chaque fragment (laisser de la marge)
    private Map<String, byte[]> fileCache = new HashMap<>();
    // Pour la reconstruction des fragments audio
    private Map<String, Map<Integer, String>> audioFragments = new HashMap<>();
    private Map<String, Integer> audioFragmentCounts = new HashMap<>();
    private File downloadFolder;
    private volatile boolean isConnected = false;
    private volatile long lastPongTime = 0;
    private Thread listenThread;
    private Thread connectionCheckThread;
    private volatile boolean showReconnectDialog = false;
    private Stage primaryStage;
    private boolean isDarkMode = false;
    private Label statusLabel;
    private Circle statusIndicator;
    private boolean isRecording = false;
    private AudioFormat audioFormat;
    private TargetDataLine microphone;
    private Thread recordingThread;
    private SourceDataLine speaker;
    private Thread playbackThread;
    private volatile boolean isPlaying = false;

    @Override
    public void start(Stage stage) {
        this.primaryStage = stage;
        
        // Demander le nom d'utilisateur
        TextInputDialog dialog = new TextInputDialog();
        dialog.setTitle("Connexion au chat UDP");
        dialog.setHeaderText("Entrez votre nom");
        dialog.setContentText("Nom d'utilisateur:");
        
        Optional<String> result = dialog.showAndWait();
        if (!result.isPresent() || result.get().trim().isEmpty()) {
            showAlert("Nom invalide.", Alert.AlertType.ERROR);
            Platform.exit();
            return;
        }
        
        username = result.get().trim();

        // Créer le dossier de téléchargement
        downloadFolder = new File("downloads_" + username);
        if (!downloadFolder.exists()) {
            downloadFolder.mkdirs();
        }

        // Interface principale
        BorderPane root = new BorderPane();
        root.getStyleClass().add("root");
        
        // En-tête avec thème et statut
        HBox header = new HBox(15);
        header.getStyleClass().add("header");
        header.setAlignment(Pos.CENTER_LEFT);
        header.setPadding(new Insets(15, 20, 15, 20));
        
        HBox leftHeader = new HBox(10);
        leftHeader.setAlignment(Pos.CENTER_LEFT);
        
        statusIndicator = new Circle(6);
        statusIndicator.setFill(Color.web("#ff9800")); // Orange pour "Connexion..."
        statusIndicator.getStyleClass().add("status-indicator");
        
        statusLabel = new Label("Connexion...");
        statusLabel.setFont(Font.font("Segoe UI", 12));
        statusLabel.setTextFill(Color.WHITE);
        
        Label titleLabel = new Label("Chat UDP - " + username);
        titleLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 18));
        titleLabel.setTextFill(Color.WHITE);
        
        leftHeader.getChildren().addAll(statusIndicator, statusLabel, titleLabel);
        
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
        header.getChildren().addAll(leftHeader, rightHeader);
        root.setTop(header);

        // Zone de chat
        chatContainer = new VBox(10);
        chatContainer.setPadding(new Insets(15));
        chatContainer.getStyleClass().add("chat-container");
        
        chatScroll = new ScrollPane(chatContainer);
        chatScroll.setFitToWidth(true);
        chatScroll.setFitToHeight(true);
        chatScroll.getStyleClass().add("chat-scroll");
        chatScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        chatScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        root.setCenter(chatScroll);

        // Zone de saisie en bas
        HBox bottomPanel = new HBox(10);
        bottomPanel.setPadding(new Insets(15));
        bottomPanel.getStyleClass().add("bottom-panel");
        bottomPanel.setAlignment(Pos.CENTER_LEFT);

        recipientsBox = new ComboBox<>();
        recipientsBox.getItems().add("Tous");
        recipientsBox.setValue("Tous");
        recipientsBox.setPrefWidth(150);
        recipientsBox.getStyleClass().add("combo-box");

        HBox inputBox = new HBox(8);
        inputBox.setAlignment(Pos.CENTER_LEFT);
        
        textField = new TextField();
        textField.setPromptText("Tapez votre message...");
        textField.setPrefHeight(40);
        textField.getStyleClass().add("text-field");
        HBox.setHgrow(textField, Priority.ALWAYS);

        attachButton = new Button("📎");
        attachButton.setTooltip(new Tooltip("Envoyer un fichier"));
        attachButton.getStyleClass().add("icon-button");
        attachButton.setPrefSize(40, 40);

        voiceButton = new Button("🎤");
        voiceButton.setTooltip(new Tooltip("Enregistrer un message vocal"));
        voiceButton.getStyleClass().add("icon-button");
        voiceButton.setPrefSize(40, 40);
        voiceButton.setOnAction(e -> recordVoiceMessage());

        sendButton = new Button("Envoyer");
        sendButton.getStyleClass().add("send-button");
        sendButton.setPrefHeight(40);
        sendButton.setPrefWidth(100);

        clearButton = new Button("🗑");
        clearButton.setTooltip(new Tooltip("Effacer le chat"));
        clearButton.getStyleClass().add("icon-button");
        clearButton.setPrefSize(40, 40);
        clearButton.setOnAction(e -> clearChat());

        inputBox.getChildren().addAll(textField, attachButton, voiceButton, clearButton, sendButton);
        bottomPanel.getChildren().addAll(recipientsBox, inputBox);
        root.setBottom(bottomPanel);

        // Initialiser la connexion
        try {
            socket = new DatagramSocket();
            socket.setSoTimeout(0);
            serverAddress = InetAddress.getByName("127.0.0.1");
            updateStatusConnecting(); // Commencer avec statut "Connexion..."
        } catch (Exception e) { 
            e.printStackTrace(); 
            updateStatus(false);
            showAlert("Erreur socket.", Alert.AlertType.ERROR);
            Platform.exit();
            return;
        }

        sendMessage("CONNECT:" + username);
        listenThread = new Thread(this::listenMessages);
        listenThread.setDaemon(true);
        listenThread.start();
        
        // Démarrer la vérification périodique de la connexion
        startConnectionCheck();

        // Événements
        sendButton.setOnAction(e -> sendChatMessage());
        textField.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ENTER) {
                sendChatMessage();
            }
        });
        attachButton.setOnAction(e -> chooseAndSendFile());

        Scene scene = new Scene(root, 1000, 750);
        loadCSS(scene);
        stage.setTitle("Client UDP - " + username);
        stage.setScene(scene);
        stage.setMinWidth(800);
        stage.setMinHeight(600);
        stage.setOnCloseRequest(e -> {
            if (isRecording) {
                stopRecording();
            }
            stopAudioPlayback();
            if (socket != null && !socket.isClosed()) {
                try {
                    socket.close();
                } catch (Exception ex) {
                    // Ignorer
                }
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

    private void updateStatus(boolean online) {
        Platform.runLater(() -> {
            if (online) {
                statusIndicator.setFill(Color.web("#4CAF50")); // Vert
                statusLabel.setText("En ligne");
            } else {
                statusIndicator.setFill(Color.web("#f44336")); // Rouge
                statusLabel.setText("Hors ligne");
            }
        });
    }
    
    private void updateStatusConnecting() {
        Platform.runLater(() -> {
            statusIndicator.setFill(Color.web("#ff9800")); // Orange
            statusLabel.setText("Connexion...");
        });
    }
    
    private void startConnectionCheck() {
        // Thread pour vérifier périodiquement la connexion au serveur
        connectionCheckThread = new Thread(() -> {
            while (socket != null && !socket.isClosed()) {
                try {
                    Thread.sleep(3000); // Vérifier toutes les 3 secondes
                    
                    // Vérifier si on n'a pas reçu de réponse depuis plus de 9 secondes (3 tentatives)
                    long currentTime = System.currentTimeMillis();
                    if (lastPongTime > 0 && (currentTime - lastPongTime) > 9000 && isConnected) {
                        // Le serveur ne répond plus depuis plusieurs tentatives, on est déconnecté
                        isConnected = false;
                        Platform.runLater(() -> {
                            if (!showReconnectDialog) {
                                showReconnectDialog = true;
                                handleServerStopped("Connexion au serveur perdue. Le serveur ne répond plus.");
                            }
                        });
                    }
                    
                    // Envoyer un message de test pour vérifier la connexion
                    if (socket != null && !socket.isClosed()) {
                        sendMessage("PING:" + username);
                    }
                } catch (InterruptedException e) {
                    break;
                } catch (Exception e) {
                    // En cas d'erreur, on considère qu'on est déconnecté
                    if (isConnected) {
                        isConnected = false;
                        Platform.runLater(() -> {
                            updateStatus(false);
                            if (!showReconnectDialog) {
                                showReconnectDialog = true;
                                handleServerStopped("Erreur de connexion: " + e.getMessage());
                            }
                        });
                    }
                }
            }
        });
        connectionCheckThread.setDaemon(true);
        connectionCheckThread.start();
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

    private void sendChatMessage() {
        String msg = textField.getText().trim();
        if (!msg.isEmpty()) {
            String recipient = recipientsBox.getValue();
            String payload = msg;
            if (!"Tous".equals(recipient)) payload = "PRIVATE:" + recipient + ":" + msg;
            sendMessage(payload);
            addMessageBubble("Vous", msg, true);
            textField.clear();
        }
    }

    private void chooseAndSendFile() {
        FileChooser fileChooser = new FileChooser();
        fileChooser.setTitle("Choisir un fichier à envoyer");
        File file = fileChooser.showOpenDialog(primaryStage);
        if (file != null) {
            new Thread(() -> processAndSendFile(file)).start();
        }
    }

    private void processAndSendFile(File file) {
        try {
            long fileSize = file.length();
            String fileName = file.getName();
            String fileExtension = getFileExtension(fileName);
            boolean isAudio = isAudioFile(fileName);
            String fileType;
            
            if (isAudio) {
                fileType = "AUDIO";
            } else if (isImageFile(fileExtension)) {
                fileType = "IMAGE";
            } else {
                fileType = "FILE";
            }
            
            if (fileSize > MAX_UDP_PACKET - 2000 && !isAudio) {
                String fileInfo = "BIGFILE:" + fileName + ":" + fileSize + ":" + fileType;
                String recipient = recipientsBox.getValue();
                String payload = fileInfo;
                if (!"Tous".equals(recipient)) payload = "PRIVATE:" + recipient + ":" + fileInfo;
                
                sendMessage(payload);
                Platform.runLater(() -> addFileInfoBubble("Vous", fileName, fileSize, true, fileInfo));
                return;
            }

            byte[] fileBytes = Files.readAllBytes(file.toPath());
            String b64 = Base64.getEncoder().encodeToString(fileBytes);
            
            String recipient = recipientsBox.getValue();
            
            // Pour les fichiers audio, vérifier si fragmentation nécessaire
            if ("AUDIO".equals(fileType)) {
            String fileMessage = fileType + ":" + fileName + ":" + b64;
                String testPayload = fileMessage;
                if (!"Tous".equals(recipient)) {
                    testPayload = "PRIVATE:" + recipient + ":" + fileMessage;
                }
                
                byte[] payloadBytes = testPayload.getBytes(StandardCharsets.UTF_8);
                
                // Si trop grand, fragmenter
                if (payloadBytes.length > MAX_UDP_PACKET) {
                    fragmentAndSendAudio(fileName, b64, recipient);
                    // Afficher le message localement
                    double duration = calculateAudioDuration(fileBytes, fileName);
                    Platform.runLater(() -> addAudioBubble("Vous", fileName, fileBytes, duration, true));
                    return;
                } else {
                    // Envoi normal si assez petit
                    sendMessage(testPayload);
                    double duration = calculateAudioDuration(fileBytes, fileName);
                    Platform.runLater(() -> addAudioBubble("Vous", fileName, fileBytes, duration, true));
                    return;
                }
            }
            
            // Pour les autres types de fichiers (non audio)
            String fileMessage = fileType + ":" + fileName + ":" + b64;
            String payload = fileMessage;
            if (!"Tous".equals(recipient)) {
                payload = "PRIVATE:" + recipient + ":" + fileMessage;
            }
            
            byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
            if (payloadBytes.length > MAX_UDP_PACKET) {
                Platform.runLater(() -> {
                    showAlert("Le fichier est trop volumineux (" + formatFileSize(payloadBytes.length) + 
                            "). Limite: " + formatFileSize(MAX_UDP_PACKET), Alert.AlertType.WARNING);
                });
                return;
            }
            
            sendMessage(payload);
            
            if ("IMAGE".equals(fileType)) {
                try {
                    BufferedImage img = ImageIO.read(file);
                    Platform.runLater(() -> addImageBubble("Vous", img, true, fileName));
                } catch (Exception e) {
                    Platform.runLater(() -> addFileBubble("Vous", fileName, fileBytes, true));
                }
            } else if ("AUDIO".equals(fileType)) {
                // Calculer la durée pour les fichiers audio
                double duration = calculateAudioDuration(fileBytes, fileName);
                Platform.runLater(() -> addAudioBubble("Vous", fileName, fileBytes, duration, true));
            } else {
                Platform.runLater(() -> addFileBubble("Vous", fileName, fileBytes, true));
            }
            
        } catch (Exception ex) { 
            ex.printStackTrace(); 
            Platform.runLater(() -> 
                showAlert("Erreur lors de l'envoi du fichier: " + ex.getMessage(), Alert.AlertType.ERROR));
        }
    }
    
    private double calculateAudioDuration(byte[] audioData, String fileName) {
        try {
            if (fileName.toLowerCase().endsWith(".wav")) {
                AudioInputStream audioInputStream = AudioSystem.getAudioInputStream(
                    new ByteArrayInputStream(audioData));
                AudioFormat format = audioInputStream.getFormat();
                long frames = audioInputStream.getFrameLength();
                double duration = (frames / format.getFrameRate());
                audioInputStream.close();
                return duration;
            }
        } catch (Exception e) {
            // Si on ne peut pas calculer, retourner 0
        }
        return 0.0;
    }
    
    private String formatDuration(double seconds) {
        if (seconds < 60) {
            return String.format("%.1f sec", seconds);
        } else {
            int minutes = (int) (seconds / 60);
            int secs = (int) (seconds % 60);
            return String.format("%d:%02d", minutes, secs);
        }
    }

    private void fragmentAndSendAudio(String fileName, String b64Data, String recipient) {
        try {
            // Générer un ID unique pour ce fichier
            String fileId = System.currentTimeMillis() + "_" + (int)(Math.random() * 10000);
            
            // Diviser la chaîne Base64 en fragments
            int totalLength = b64Data.length();
            int fragmentCount = (int) Math.ceil((double) totalLength / FRAGMENT_SIZE);
            
            for (int i = 0; i < fragmentCount; i++) {
                int start = i * FRAGMENT_SIZE;
                int end = Math.min(start + FRAGMENT_SIZE, totalLength);
                String fragment = b64Data.substring(start, end);
                
                // Format: AUDIO_FRAG:fileId:totalFragments:fragmentIndex:fileName:fragmentData
                String fragmentMessage = "AUDIO_FRAG:" + fileId + ":" + fragmentCount + ":" + i + ":" + fileName + ":" + fragment;
                
                String payload = fragmentMessage;
                if (!"Tous".equals(recipient)) {
                    payload = "PRIVATE:" + recipient + ":" + fragmentMessage;
                }
                
                // Vérifier que le fragment ne dépasse pas la limite
                byte[] payloadBytes = payload.getBytes(StandardCharsets.UTF_8);
                if (payloadBytes.length > MAX_UDP_PACKET) {
                    System.err.println("Erreur: Fragment " + i + " trop grand: " + payloadBytes.length);
                    continue;
                }
                
                sendMessage(payload);
                
                // Petit délai entre les fragments pour éviter la surcharge
                Thread.sleep(10);
            }
        } catch (Exception e) {
            e.printStackTrace();
            Platform.runLater(() -> 
                showAlert("Erreur lors de la fragmentation: " + e.getMessage(), Alert.AlertType.ERROR));
        }
    }

    private String getFileExtension(String fileName) {
        int lastDot = fileName.lastIndexOf('.');
        return (lastDot == -1) ? "" : fileName.substring(lastDot + 1).toLowerCase();
    }

    private boolean isImageFile(String extension) {
        return extension.equals("jpg") || extension.equals("jpeg") || 
               extension.equals("png") || extension.equals("gif") || 
               extension.equals("bmp") || extension.equals("webp");
    }

    private void sendMessage(String msg) {
        try {
            if (socket == null || socket.isClosed()) {
                return;
            }
            byte[] data = msg.getBytes(StandardCharsets.UTF_8);
            if (data.length > MAX_UDP_PACKET) { 
                Platform.runLater(() -> showAlert("Message trop grand.", Alert.AlertType.WARNING));
                return; 
            }
            DatagramPacket packet = new DatagramPacket(data, data.length, serverAddress, serverPort);
            socket.send(packet);
        } catch (Exception e) {
            e.printStackTrace();
            // Ne pas mettre à jour le statut ici, laisser le système de vérification le faire
            // updateStatus(false);
        }
    }

    private void listenMessages() {
        try {
            byte[] buffer = new byte[MAX_UDP_PACKET];
            while (true) {
                DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
                socket.receive(packet);
                String message = new String(packet.getData(), 0, packet.getLength(), StandardCharsets.UTF_8);

                // Mettre à jour le statut à "En ligne" dès qu'on reçoit un message du serveur
                boolean wasDisconnected = !isConnected;
                isConnected = true;
                showReconnectDialog = false;
                lastPongTime = System.currentTimeMillis(); // Mettre à jour le temps de dernière réponse pour tous les messages
                updateStatus(true);
                
                // Si on était déconnecté et qu'on reçoit maintenant un message, c'est qu'on s'est reconnecté
                if (wasDisconnected) {
                    Platform.runLater(() -> {
                        addMessageBubble("Système", "Connexion au serveur rétablie !", false);
                    });
                }
                
                if (message.equals("PONG")) {
                    // Réponse au ping, connexion confirmée
                    // Le statut et lastPongTime sont déjà mis à jour ci-dessus
                } else if (message.startsWith("SERVER_STOPPED:")) {
                    String reason = message.substring(15);
                    Platform.runLater(() -> handleServerStopped(reason));
                } else if (message.startsWith("LIST:")) {
                    String[] users = message.substring(5).split(",");
                    Platform.runLater(() -> {
                        recipientsBox.getItems().clear();
                        recipientsBox.getItems().add("Tous");
                        for (String user : users) {
                            if (!user.equals(username) && !user.isEmpty()) {
                                recipientsBox.getItems().add(user);
                            }
                        }
                        recipientsBox.setValue("Tous");
                    });
                } else if (message.startsWith("PRIVATE:")) {
                    String[] parts = message.split(":", 3);
                    if (parts.length == 3) {
                        String sender = parts[1];
                        String payload = parts[2];
                        // Vérifier si c'est un fragment audio
                        if (payload != null && payload.startsWith("AUDIO_FRAG:")) {
                            handleIncomingAudioFragment(payload, true, sender);
                        } else if (payload != null && payload.startsWith("AUDIO:")) {
                            handleIncomingAudioMessage(payload, true, sender);
                        } else if (payload != null) {
                            handleIncomingMessage(payload, true, sender);
                        } else {
                            System.err.println("Erreur: payload est null dans message PRIVATE");
                    }
                } else {
                        System.err.println("Erreur parsing PRIVATE: parts.length = " + parts.length + ", message length = " + message.length());
                    }
                } else if (message.startsWith("AUDIO_FRAG:")) {
                    handleIncomingAudioFragment(message, false, null);
                } else {
                    String sender = null;
                    String payload = message;
                    if (message.contains(" : ")) {
                        int colonIndex = message.indexOf(" : ");
                        sender = message.substring(0, colonIndex);
                        payload = message.substring(colonIndex + 3);
                    }
                    handleIncomingMessage(payload, false, sender);
                }
            }
        } catch (Exception e) {
            e.printStackTrace();
            isConnected = false;
            updateStatus(false);
            // Si le thread d'écoute s'arrête, déclencher la reconnexion
            Platform.runLater(() -> {
                if (!showReconnectDialog && socket != null && !socket.isClosed()) {
                    showReconnectDialog = true;
                    handleServerStopped("Erreur de connexion: " + e.getMessage());
                }
            });
        }
    }

    private void handleIncomingAudioFragment(String fragmentMessage, boolean isPrivate, String sender) {
        try {
            // Format: AUDIO_FRAG:fileId:totalFragments:fragmentIndex:fileName:fragmentData
            String[] parts = fragmentMessage.split(":", 6);
            if (parts.length != 6) {
                System.err.println("Erreur: Format de fragment invalide. Parts: " + parts.length);
                return;
            }
            
            String fileId = parts[1];
            int totalFragments = Integer.parseInt(parts[2]);
            int fragmentIndex = Integer.parseInt(parts[3]);
            String fileName = parts[4];
            String fragmentData = parts[5];
            
            // Créer une clé unique pour ce fichier (inclure le sender pour éviter les collisions)
            String fragmentKey = (sender != null ? sender + "_" : "") + fileId;
            
            // Initialiser la map de fragments si nécessaire
            if (!audioFragments.containsKey(fragmentKey)) {
                audioFragments.put(fragmentKey, new HashMap<>());
                audioFragmentCounts.put(fragmentKey, totalFragments);
            }
            
            // Stocker le fragment
            audioFragments.get(fragmentKey).put(fragmentIndex, fragmentData);
            
            // Vérifier si tous les fragments sont reçus
            Map<Integer, String> fragments = audioFragments.get(fragmentKey);
            if (fragments.size() == totalFragments) {
                // Reconstruire le fichier complet
                StringBuilder completeB64 = new StringBuilder();
                for (int i = 0; i < totalFragments; i++) {
                    String frag = fragments.get(i);
                    if (frag == null) {
                        System.err.println("Erreur: Fragment " + i + " manquant pour " + fragmentKey);
                        // Nettoyer et abandonner
                        audioFragments.remove(fragmentKey);
                        audioFragmentCounts.remove(fragmentKey);
                        return;
                    }
                    completeB64.append(frag);
                }
                
                // Décoder et traiter comme un message audio normal
                String completeAudioMessage = "AUDIO:" + fileName + ":" + completeB64.toString();
                handleIncomingAudioMessage(completeAudioMessage, isPrivate, sender);
                
                // Nettoyer les fragments
                audioFragments.remove(fragmentKey);
                audioFragmentCounts.remove(fragmentKey);
            }
        } catch (Exception e) {
            e.printStackTrace();
            System.err.println("Erreur lors de la reconstruction du fragment audio: " + e.getMessage());
        }
    }
    
    private void handleIncomingMessage(String payload, boolean isPrivate, String sender) {
        if (payload.startsWith("IMAGE:")) {
            handleIncomingImageMessage(payload, isPrivate, sender);
        } else if (payload.startsWith("AUDIO:")) {
            handleIncomingAudioMessage(payload, isPrivate, sender);
        } else if (payload.startsWith("FILE:")) {
            handleIncomingFileMessage(payload, isPrivate, sender);
        } else if (payload.startsWith("BIGFILE:")) {
            handleIncomingBigFileMessage(payload, isPrivate, sender);
        } else {
            String prefix = sender != null ? sender + (isPrivate ? " (privé)" : "") : null;
            Platform.runLater(() -> addMessageBubble(prefix, payload, false));
        }
    }
   
    private void handleIncomingImageMessage(String payload, boolean isPrivate, String sender) {
        try {
            String[] parts = payload.split(":", 3);
            if (parts.length < 3) return;
            
            byte[] imgBytes = Base64.getDecoder().decode(parts[2]);
            BufferedImage img = ImageIO.read(new ByteArrayInputStream(imgBytes));
            String prefix = sender != null ? sender + (isPrivate ? " (privé)" : "") : null;
            Platform.runLater(() -> addImageBubble(prefix, img, false, parts[1]));
        } catch (Exception e) { 
            e.printStackTrace();
            try {
                String[] parts = payload.split(":", 3);
                if (parts.length >= 2) {
                    String prefix = sender != null ? sender + (isPrivate ? " (privé)" : "") : null;
                    byte[] fileBytes = Base64.getDecoder().decode(parts[2]);
                    Platform.runLater(() -> addFileBubble(prefix, parts[1], fileBytes, false));
                }
            } catch (Exception ex) {
                ex.printStackTrace();
            }
        }
    }

    private void handleIncomingAudioMessage(String payload, boolean isPrivate, String sender) {
        try {
            // Parser le payload AUDIO:filename:base64data
            String[] parts = payload.split(":", 3);
            if (parts.length < 3) {
                System.err.println("Erreur parsing audio: parts.length = " + parts.length + ", payload = " + payload.substring(0, Math.min(100, payload.length())));
                Platform.runLater(() -> 
                    showAlert("Erreur: Format de message vocal invalide.", Alert.AlertType.ERROR));
                return;
            }
            
            String fileName = parts[1];
            String base64Data = parts[2];
            
            // Vérifier que les données Base64 ne sont pas vides
            if (base64Data == null || base64Data.trim().isEmpty()) {
                System.err.println("Erreur: Données audio vides");
                Platform.runLater(() -> 
                    showAlert("Erreur: Le message vocal est vide.", Alert.AlertType.ERROR));
                return;
            }
            
            // Décoder les données audio
            byte[] audioBytes;
            try {
                audioBytes = Base64.getDecoder().decode(base64Data);
                if (audioBytes.length == 0) {
                    Platform.runLater(() -> 
                        showAlert("Erreur: Impossible de décoder le message vocal.", Alert.AlertType.ERROR));
                    return;
                }
            } catch (IllegalArgumentException e) {
                System.err.println("Erreur décodage Base64: " + e.getMessage());
                Platform.runLater(() -> 
                    showAlert("Erreur: Impossible de décoder le message vocal. Le message a peut-être été tronqué.", Alert.AlertType.ERROR));
                return;
            }
            
            double duration = calculateAudioDuration(audioBytes, fileName);
            String prefix = sender != null ? sender + (isPrivate ? " (privé)" : "") : null;
            
            Platform.runLater(() -> addAudioBubble(prefix, fileName, audioBytes, duration, false));
            
        } catch (Exception e) {
            e.printStackTrace();
            Platform.runLater(() -> 
                showAlert("Erreur lors du traitement du message vocal: " + e.getMessage(), Alert.AlertType.ERROR));
        }
    }

    private void handleIncomingFileMessage(String payload, boolean isPrivate, String sender) {
        try {
            String[] parts = payload.split(":", 3);
            if (parts.length < 3) return;
            
            String fileName = parts[1];
            byte[] fileBytes = Base64.getDecoder().decode(parts[2]);
            String prefix = sender != null ? sender + (isPrivate ? " (privé)" : "") : null;
            
            Platform.runLater(() -> addFileBubble(prefix, fileName, fileBytes, false));
            
        } catch (Exception e) { 
            e.printStackTrace();
            Platform.runLater(() -> 
                showAlert("Erreur lors du traitement du fichier: " + e.getMessage(), Alert.AlertType.ERROR));
        }
    }

    private void handleIncomingBigFileMessage(String payload, boolean isPrivate, String sender) {
        try {
            String[] parts = payload.split(":", 4);
            if (parts.length < 4) return;
            
            String fileName = parts[1];
            long fileSize = Long.parseLong(parts[2]);
            String fileType = parts[3];
            String prefix = sender != null ? sender + (isPrivate ? " (privé)" : "") : null;
            
            Platform.runLater(() -> addFileInfoBubble(prefix, fileName, fileSize, false, payload));
            
        } catch (Exception e) { 
            e.printStackTrace();
            Platform.runLater(() -> 
                showAlert("Erreur lors du traitement du fichier: " + e.getMessage(), Alert.AlertType.ERROR));
        }
    }

    private void addMessageBubble(String sender, String text, boolean mine) {
        VBox messageBox = new VBox(5);
        messageBox.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        messageBox.setPadding(new Insets(8, 15, 8, 15));

        HBox bubbleContainer = new HBox(8);
        bubbleContainer.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        bubbleContainer.setMaxWidth(500);

        VBox contentBox = new VBox(4);
        
        if (sender != null && !mine) {
            Label senderLabel = new Label(sender);
            senderLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 11));
            senderLabel.getStyleClass().add("sender-label");
            contentBox.getChildren().add(senderLabel);
        }

        HBox bubble = new HBox();
        bubble.setAlignment(Pos.CENTER_LEFT);
        bubble.setPadding(new Insets(10, 15, 10, 15));
        bubble.setMaxWidth(400);
        bubble.getStyleClass().add(mine ? "message-bubble-mine" : "message-bubble-other");

        Label textLabel = new Label(text);
        textLabel.setWrapText(true);
        textLabel.setFont(Font.font("Segoe UI", 14));
        textLabel.getStyleClass().add("message-text");
        bubble.getChildren().add(textLabel);

        contentBox.getChildren().add(bubble);
        bubbleContainer.getChildren().add(contentBox);
        messageBox.getChildren().add(bubbleContainer);
        
        Platform.runLater(() -> {
            chatContainer.getChildren().add(messageBox);
            scrollToBottom();
        });
    }

    private void addImageBubble(String sender, BufferedImage img, boolean mine, String fileName) {
        VBox messageBox = new VBox(5);
        messageBox.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        messageBox.setPadding(new Insets(8, 15, 8, 15));

        HBox bubbleContainer = new HBox(8);
        bubbleContainer.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        bubbleContainer.setMaxWidth(500);

        VBox contentBox = new VBox(4);
        
        if (sender != null && !mine) {
            Label senderLabel = new Label(sender);
            senderLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 11));
            senderLabel.getStyleClass().add("sender-label");
            contentBox.getChildren().add(senderLabel);
        }

        VBox imageContainer = new VBox(5);
        imageContainer.getStyleClass().add(mine ? "message-bubble-mine" : "message-bubble-other");
        imageContainer.setPadding(new Insets(5));
        imageContainer.setMaxWidth(350);

        try {
            Image fxImage = convertToFxImage(img);
            ImageView imageView = new ImageView(fxImage);
            imageView.setFitWidth(300);
            imageView.setFitHeight(200);
            imageView.setPreserveRatio(true);
            imageView.setSmooth(true);
            imageView.getStyleClass().add("chat-image");
            
            // Ajouter un effet de zoom au survol
            imageView.setOnMouseEntered(e -> {
                imageView.setFitWidth(320);
                imageView.setFitHeight(220);
            });
            imageView.setOnMouseExited(e -> {
                imageView.setFitWidth(300);
                imageView.setFitHeight(200);
            });
            
            imageView.setOnMouseClicked(e -> showImagePreview(fxImage, fileName));
            
            Label imageLabel = new Label(fileName);
            imageLabel.setFont(Font.font("Segoe UI", 10));
            imageLabel.getStyleClass().add("image-label");
            
            imageContainer.getChildren().addAll(imageView, imageLabel);
        } catch (Exception e) {
            Label errorLabel = new Label("Erreur d'affichage de l'image");
            imageContainer.getChildren().add(errorLabel);
        }

        contentBox.getChildren().add(imageContainer);
        bubbleContainer.getChildren().add(contentBox);
        messageBox.getChildren().add(bubbleContainer);
        
        Platform.runLater(() -> {
            chatContainer.getChildren().add(messageBox);
            scrollToBottom();
        });
    }

    private void showImagePreview(Image image, String fileName) {
        Stage previewStage = new Stage();
        previewStage.setTitle("Preview: " + fileName);
        
        ImageView previewView = new ImageView(image);
        previewView.setPreserveRatio(true);
        previewView.setSmooth(true);
        
        ScrollPane scrollPane = new ScrollPane(previewView);
        scrollPane.setFitToWidth(true);
        scrollPane.setFitToHeight(true);
        
        Scene previewScene = new Scene(scrollPane, 800, 600);
        previewStage.setScene(previewScene);
        previewStage.show();
    }

    private void addFileBubble(String sender, String fileName, byte[] fileBytes, boolean mine) {
        // Vérifier si c'est un fichier audio
        boolean isAudioFile = isAudioFile(fileName);
        
        VBox messageBox = new VBox(5);
        messageBox.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        messageBox.setPadding(new Insets(8, 15, 8, 15));

        HBox bubbleContainer = new HBox(8);
        bubbleContainer.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        bubbleContainer.setMaxWidth(500);

        VBox contentBox = new VBox(4);
        
        if (sender != null && !mine) {
            Label senderLabel = new Label(sender);
            senderLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 11));
            senderLabel.getStyleClass().add("sender-label");
            contentBox.getChildren().add(senderLabel);
        }

        HBox bubble = new HBox(12);
        bubble.setAlignment(Pos.CENTER_LEFT);
        bubble.setPadding(new Insets(12, 15, 12, 15));
        bubble.setMaxWidth(400);
        bubble.getStyleClass().add(mine ? "message-bubble-mine" : "message-bubble-other");
        
        if (isAudioFile) {
            // Interface pour les fichiers audio avec contrôles
            Label audioIcon = new Label("🎤");
            audioIcon.setFont(Font.font(24));
            
            VBox audioInfoBox = new VBox(6);
            
            Label nameLabel = new Label(fileName);
            nameLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
            nameLabel.getStyleClass().add("file-name");
            
            Label sizeLabel = new Label(formatFileSize(fileBytes.length));
            sizeLabel.setFont(Font.font("Segoe UI", 11));
            sizeLabel.getStyleClass().add("file-size");
            
            // Contrôles audio
            HBox controlsBox = new HBox(8);
            controlsBox.setAlignment(Pos.CENTER_LEFT);
            
            Button playButton = new Button("▶");
            playButton.getStyleClass().add("audio-control-button");
            playButton.setPrefSize(35, 35);
            playButton.setFont(Font.font(14));
            playButton.setTooltip(new Tooltip("Lire"));
            
            Button stopButton = new Button("⏹");
            stopButton.getStyleClass().add("audio-control-button");
            stopButton.setPrefSize(35, 35);
            stopButton.setFont(Font.font(14));
            stopButton.setTooltip(new Tooltip("Arrêter"));
            stopButton.setDisable(true);
            
            Button downloadButton = new Button("💾");
            downloadButton.getStyleClass().add("audio-control-button");
            downloadButton.setPrefSize(35, 35);
            downloadButton.setFont(Font.font(14));
            downloadButton.setTooltip(new Tooltip("Télécharger"));
            
            AtomicBoolean localIsPlaying = new AtomicBoolean(false);
            
            playButton.setOnAction(e -> {
                if (localIsPlaying.get()) {
                    // Pause/Stop
                    stopAudioPlayback();
                    localIsPlaying.set(false);
                    playButton.setText("▶");
                    stopButton.setDisable(true);
                } else {
                    // Arrêter toute autre lecture en cours
                    stopAudioPlayback();
                    // Play avec callback pour mettre à jour l'état
                    playAudio(fileBytes, fileName, () -> {
                        Platform.runLater(() -> {
                            localIsPlaying.set(false);
                            playButton.setText("▶");
                            stopButton.setDisable(true);
                        });
                    });
                    localIsPlaying.set(true);
                    playButton.setText("⏸");
                    stopButton.setDisable(false);
                }
            });
            
            stopButton.setOnAction(e -> {
                stopAudioPlayback();
                localIsPlaying.set(false);
                playButton.setText("▶");
                stopButton.setDisable(true);
            });
            
            downloadButton.setOnAction(e -> downloadAndOpenFile(fileName, fileBytes));
            
            controlsBox.getChildren().addAll(playButton, stopButton, downloadButton);
            
            audioInfoBox.getChildren().addAll(nameLabel, sizeLabel, controlsBox);
            bubble.getChildren().addAll(audioIcon, audioInfoBox);
        } else {
            // Interface normale pour les autres fichiers
            bubble.setCursor(javafx.scene.Cursor.HAND);
            
            Label fileIcon = new Label("📄");
            fileIcon.setFont(Font.font(24));

            VBox infoBox = new VBox(4);
            Label nameLabel = new Label(fileName);
            nameLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
            nameLabel.getStyleClass().add("file-name");

            Label sizeLabel = new Label(formatFileSize(fileBytes.length));
            sizeLabel.setFont(Font.font("Segoe UI", 11));
            sizeLabel.getStyleClass().add("file-size");

            infoBox.getChildren().addAll(nameLabel, sizeLabel);
            bubble.getChildren().addAll(fileIcon, infoBox);

            bubble.setOnMouseClicked(e -> downloadAndOpenFile(fileName, fileBytes));
        }

        contentBox.getChildren().add(bubble);
        bubbleContainer.getChildren().add(contentBox);
        messageBox.getChildren().add(bubbleContainer);
        
        Platform.runLater(() -> {
            chatContainer.getChildren().add(messageBox);
            scrollToBottom();
        });
    }
    
    private boolean isAudioFile(String fileName) {
        String ext = getFileExtension(fileName).toLowerCase();
        return ext.equals("wav") || ext.equals("mp3") || ext.equals("ogg") || 
               ext.equals("aac") || ext.equals("m4a") || ext.equals("flac");
    }
    
    private void playAudio(byte[] audioData, String fileName, Runnable onFinished) {
        new Thread(() -> {
            try {
                // Arrêter toute lecture en cours
                stopAudioPlayback();
                
                // Pour les fichiers WAV, on peut les lire directement
                if (fileName.toLowerCase().endsWith(".wav")) {
                    AudioInputStream audioInputStream = AudioSystem.getAudioInputStream(
                        new ByteArrayInputStream(audioData));
                    
                    AudioFormat format = audioInputStream.getFormat();
                    DataLine.Info info = new DataLine.Info(SourceDataLine.class, format);
                    
                    try {
                        speaker = (SourceDataLine) AudioSystem.getLine(info);
                        speaker.open(format);
                        speaker.start();
                    } catch (LineUnavailableException ex) {
                        Platform.runLater(() -> 
                            showAlert("Impossible d'ouvrir le périphérique audio.", Alert.AlertType.WARNING));
                        return;
                    }
                    
                    isPlaying = true;
                    playbackThread = new Thread(() -> {
                        try {
                            byte[] buffer = new byte[4096];
                            int bytesRead;
                            while ((bytesRead = audioInputStream.read(buffer)) != -1 && isPlaying) {
                                if (speaker != null && speaker.isOpen() && isPlaying) {
                                    speaker.write(buffer, 0, bytesRead);
                                } else {
                                    break;
                                }
                            }
                        } catch (Exception e) {
                            e.printStackTrace();
                        } finally {
                            if (speaker != null && speaker.isOpen()) {
                                speaker.drain();
                                speaker.stop();
                                speaker.close();
                            }
                            isPlaying = false;
                            if (onFinished != null) {
                                Platform.runLater(onFinished);
                            }
                        }
                    });
                    
                    playbackThread.start();
                } else {
                    // Pour les autres formats, télécharger et ouvrir
                    Platform.runLater(() -> {
                        showAlert("Format audio non supporté pour la lecture directe.\n" +
                                "Le fichier sera téléchargé et ouvert avec votre lecteur par défaut.", 
                                Alert.AlertType.INFORMATION);
                        downloadAndOpenFile(fileName, audioData);
                    });
                }
            } catch (Exception e) {
                Platform.runLater(() -> {
                    showAlert("Erreur lors de la lecture audio: " + e.getMessage(), Alert.AlertType.ERROR);
                });
                e.printStackTrace();
                isPlaying = false;
                if (onFinished != null) {
                    Platform.runLater(onFinished);
                }
            }
        }).start();
    }
    
    private void stopAudioPlayback() {
        isPlaying = false;
        if (speaker != null && speaker.isOpen()) {
            speaker.stop();
            speaker.close();
        }
        if (playbackThread != null && playbackThread.isAlive()) {
            playbackThread.interrupt();
        }
    }

    private void addAudioBubble(String sender, String fileName, byte[] audioBytes, double duration, boolean mine) {
        VBox messageBox = new VBox(5);
        messageBox.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        messageBox.setPadding(new Insets(8, 15, 8, 15));

        HBox bubbleContainer = new HBox(8);
        bubbleContainer.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        bubbleContainer.setMaxWidth(500);

        VBox contentBox = new VBox(4);
        
        if (sender != null && !mine) {
            Label senderLabel = new Label(sender);
            senderLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 11));
            senderLabel.getStyleClass().add("sender-label");
            contentBox.getChildren().add(senderLabel);
        }

        HBox bubble = new HBox(12);
        bubble.setAlignment(Pos.CENTER_LEFT);
        bubble.setPadding(new Insets(12, 15, 12, 15));
        bubble.setMaxWidth(400);
        bubble.getStyleClass().add(mine ? "message-bubble-mine" : "message-bubble-other");
        bubble.getStyleClass().add("audio-bubble");
        
        // Icône microphone
        Label audioIcon = new Label("🎤");
        audioIcon.setFont(Font.font(28));
        
        VBox audioInfoBox = new VBox(6);
        
        // Label "Message vocal"
        Label voiceLabel = new Label("Message vocal");
        voiceLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
        voiceLabel.getStyleClass().add("voice-label");
        
        // Durée
        Label durationLabel = new Label("⏱ " + formatDuration(duration));
        durationLabel.setFont(Font.font("Segoe UI", 11));
        durationLabel.getStyleClass().add("duration-label");
        
        // Contrôles audio
        HBox controlsBox = new HBox(8);
        controlsBox.setAlignment(Pos.CENTER_LEFT);
        
        Button playButton = new Button("▶");
        playButton.getStyleClass().add("audio-control-button");
        playButton.setPrefSize(40, 40);
        playButton.setFont(Font.font(16));
        playButton.setTooltip(new Tooltip("Lire"));
        
        Button stopButton = new Button("⏹");
        stopButton.getStyleClass().add("audio-control-button");
        stopButton.setPrefSize(40, 40);
        stopButton.setFont(Font.font(16));
        stopButton.setTooltip(new Tooltip("Arrêter"));
        stopButton.setDisable(true);
        
        AtomicBoolean localIsPlaying = new AtomicBoolean(false);
        
        playButton.setOnAction(e -> {
            if (localIsPlaying.get()) {
                // Pause/Stop
                stopAudioPlayback();
                localIsPlaying.set(false);
                playButton.setText("▶");
                stopButton.setDisable(true);
            } else {
                // Arrêter toute autre lecture en cours
                stopAudioPlayback();
                // Play avec callback
                playAudio(audioBytes, fileName, () -> {
                    Platform.runLater(() -> {
                        localIsPlaying.set(false);
                        playButton.setText("▶");
                        stopButton.setDisable(true);
                    });
                });
                localIsPlaying.set(true);
                playButton.setText("⏸");
                stopButton.setDisable(false);
            }
        });
        
        stopButton.setOnAction(e -> {
            stopAudioPlayback();
            localIsPlaying.set(false);
            playButton.setText("▶");
            stopButton.setDisable(true);
        });
        
        controlsBox.getChildren().addAll(playButton, stopButton);
        
        audioInfoBox.getChildren().addAll(voiceLabel, durationLabel, controlsBox);
        bubble.getChildren().addAll(audioIcon, audioInfoBox);

        contentBox.getChildren().add(bubble);
        bubbleContainer.getChildren().add(contentBox);
        messageBox.getChildren().add(bubbleContainer);
        
        Platform.runLater(() -> {
            chatContainer.getChildren().add(messageBox);
            scrollToBottom();
        });
    }

    private void addFileInfoBubble(String sender, String fileName, long fileSize, boolean mine, String fileInfo) {
        VBox messageBox = new VBox(5);
        messageBox.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        messageBox.setPadding(new Insets(8, 15, 8, 15));

        HBox bubbleContainer = new HBox(8);
        bubbleContainer.setAlignment(mine ? Pos.CENTER_RIGHT : Pos.CENTER_LEFT);
        bubbleContainer.setMaxWidth(500);

        VBox contentBox = new VBox(4);
        
        if (sender != null && !mine) {
            Label senderLabel = new Label(sender);
            senderLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 11));
            senderLabel.getStyleClass().add("sender-label");
            contentBox.getChildren().add(senderLabel);
        }

        HBox bubble = new HBox(12);
        bubble.setAlignment(Pos.CENTER_LEFT);
        bubble.setPadding(new Insets(12, 15, 12, 15));
        bubble.setMaxWidth(400);
        bubble.getStyleClass().add(mine ? "message-bubble-mine" : "message-bubble-other");
        bubble.setCursor(javafx.scene.Cursor.HAND);

        Label fileIcon = new Label("💾");
        fileIcon.setFont(Font.font(24));

        VBox infoBox = new VBox(4);
        Label nameLabel = new Label(fileName);
        nameLabel.setFont(Font.font("Segoe UI", FontWeight.BOLD, 13));
        nameLabel.getStyleClass().add("file-name");

        Label sizeLabel = new Label("Fichier volumineux - " + formatFileSize(fileSize));
        sizeLabel.setFont(Font.font("Segoe UI", 11));
        sizeLabel.getStyleClass().add("file-size");

        Label clickLabel = new Label("Cliquez pour demander le fichier");
        clickLabel.setFont(Font.font("Segoe UI", FontPosture.ITALIC, 10));
        clickLabel.getStyleClass().add("file-hint");

        infoBox.getChildren().addAll(nameLabel, sizeLabel, clickLabel);
        bubble.getChildren().addAll(fileIcon, infoBox);

        bubble.setOnMouseClicked(e -> {
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("Demande de fichier");
            alert.setHeaderText("Voulez-vous demander l'envoi du fichier ?");
            alert.setContentText("Fichier: " + fileName + "\nTaille: " + formatFileSize(fileSize));
            
            Optional<ButtonType> result = alert.showAndWait();
            if (result.isPresent() && result.get() == ButtonType.OK) {
                showAlert("Fonctionnalité d'envoi de gros fichiers en développement.\n" +
                    "Pour le moment, utilisez des fichiers de moins de " + formatFileSize(MAX_UDP_PACKET - 2000),
                    Alert.AlertType.INFORMATION);
            }
        });

        contentBox.getChildren().add(bubble);
        bubbleContainer.getChildren().add(contentBox);
        messageBox.getChildren().add(bubbleContainer);
        
        Platform.runLater(() -> {
            chatContainer.getChildren().add(messageBox);
            scrollToBottom();
        });
    }

    private void downloadAndOpenFile(String fileName, byte[] fileBytes) {
        try {
            File outputFile = new File(downloadFolder, fileName);
            
            int counter = 1;
            String baseName = fileName;
            String extension = "";
            int dotIndex = fileName.lastIndexOf('.');
            if (dotIndex > 0) {
                baseName = fileName.substring(0, dotIndex);
                extension = fileName.substring(dotIndex);
            }
            
            while (outputFile.exists()) {
                outputFile = new File(downloadFolder, baseName + "_" + counter + extension);
                counter++;
            }
            
            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                fos.write(fileBytes);
            }
            
            Alert alert = new Alert(Alert.AlertType.CONFIRMATION);
            alert.setTitle("Fichier téléchargé");
            alert.setHeaderText("Fichier sauvegardé: " + outputFile.getName());
            alert.setContentText("Voulez-vous l'ouvrir ?");
            
            Optional<ButtonType> result = alert.showAndWait();
            if (result.isPresent() && result.get() == ButtonType.OK) {
                java.awt.Desktop.getDesktop().open(outputFile);
            }
            
        } catch (Exception e) {
            showAlert("Erreur lors du téléchargement: " + e.getMessage(), Alert.AlertType.ERROR);
        }
    }

    private String formatFileSize(long size) {
        if (size < 1024) return size + " B";
        else if (size < 1024 * 1024) return String.format("%.1f KB", size / 1024.0);
        else if (size < 1024 * 1024 * 1024) return String.format("%.1f MB", size / (1024.0 * 1024.0));
        else return String.format("%.1f GB", size / (1024.0 * 1024.0 * 1024.0));
    }

    private Image convertToFxImage(BufferedImage bufferedImage) {
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            ImageIO.write(bufferedImage, "png", out);
            ByteArrayInputStream in = new ByteArrayInputStream(out.toByteArray());
            return new Image(in);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    private void scrollToBottom() {
        Platform.runLater(() -> {
            chatScroll.setVvalue(1.0);
        });
    }

    private void handleServerStopped(String reason) {
        isConnected = false;
        updateStatus(false);
        Alert alert = new Alert(Alert.AlertType.WARNING);
        alert.setTitle("Serveur déconnecté");
        alert.setHeaderText("Connexion au serveur perdue");
        alert.setContentText(reason + "\n\nQue souhaitez-vous faire ?");
        
        ButtonType reconnectButton = new ButtonType("Réessayer la connexion");
        ButtonType quitButton = new ButtonType("Quitter");
        alert.getButtonTypes().setAll(reconnectButton, quitButton);
        
        Optional<ButtonType> result = alert.showAndWait();
        showReconnectDialog = false; // Réinitialiser le flag
        
        if (result.isPresent()) {
            if (result.get() == reconnectButton) {
                // Réessayer de se connecter
                reconnectToServer();
            } else if (result.get() == quitButton) {
                Platform.exit();
            }
        } else {
            // Si l'utilisateur ferme la fenêtre, réessayer automatiquement en arrière-plan
            new Thread(() -> {
                try {
                    Thread.sleep(1000);
                    if (!isConnected && !showReconnectDialog) {
                        reconnectToServer();
                    }
                } catch (InterruptedException e) {
                    // Ignorer
                }
            }).start();
        }
    }
    
    private void reconnectToServer() {
        new Thread(() -> {
            try {
                Platform.runLater(() -> {
                    updateStatusConnecting();
                    addMessageBubble("Système", "Tentative de reconnexion au serveur...", false);
                });
                
                // Fermer l'ancien socket si nécessaire
                if (socket != null && !socket.isClosed()) {
                    socket.close();
                }
                
                // Attendre un peu avant de recréer le socket
                Thread.sleep(500);
                
                // Recréer le socket et se reconnecter
                socket = new DatagramSocket();
                socket.setSoTimeout(0);
                serverAddress = InetAddress.getByName("127.0.0.1");
                
                // Redémarrer le thread d'écoute si nécessaire
                if (listenThread == null || !listenThread.isAlive()) {
                    listenThread = new Thread(this::listenMessages);
                    listenThread.setDaemon(true);
                    listenThread.start();
                }
                
                // Réinitialiser le temps de dernière réponse
                lastPongTime = System.currentTimeMillis();
                
                // Envoyer la demande de connexion
                sendMessage("CONNECT:" + username);
                
                // Attendre un peu pour voir si le serveur répond
                Thread.sleep(2000);
                
                // Vérifier si on a reçu une réponse du serveur
                if (isConnected) {
                    // Le serveur a répondu, pas besoin d'alerte
                    Platform.runLater(() -> {
                        addMessageBubble("Système", "Connexion au serveur rétablie !", false);
                    });
                } else {
                    // Le serveur n'a pas répondu, afficher l'alerte seulement maintenant
                    Platform.runLater(() -> {
                        updateStatus(false);
                        showAlert("Le serveur ne répond pas.\nVérifiez que le serveur est démarré et réessayez.", 
                                Alert.AlertType.WARNING);
                        // Réessayer automatiquement après 3 secondes
                        new Thread(() -> {
                            try {
                                Thread.sleep(3000);
                                if (!isConnected && !showReconnectDialog) {
                                    reconnectToServer();
                                }
                            } catch (InterruptedException ex) {
                                // Ignorer
                            }
                        }).start();
                    });
                }
                
            } catch (Exception e) {
                e.printStackTrace();
                Platform.runLater(() -> {
                    updateStatus(false);
                    // Ne pas afficher d'alerte si c'est juste une erreur temporaire
                    // Le système de vérification continuera à essayer
                });
            }
        }).start();
    }

    private void recordVoiceMessage() {
        if (isRecording) {
            // Arrêter l'enregistrement
            stopRecording();
            return;
        }
        
        // Démarrer l'enregistrement
        try {
            // Configuration audio
            audioFormat = new AudioFormat(16000.0f, 16, 1, true, false);
            DataLine.Info info = new DataLine.Info(TargetDataLine.class, audioFormat);
            
            microphone = (TargetDataLine) AudioSystem.getLine(info);
            microphone.open(audioFormat);
            
            // Créer une alerte pour l'enregistrement
            Alert recordingAlert = new Alert(Alert.AlertType.NONE);
            recordingAlert.setTitle("Enregistrement vocal");
            recordingAlert.setHeaderText("Enregistrement en cours...");
            recordingAlert.setContentText("Cliquez sur 'Arrêter' pour terminer l'enregistrement");
            
            ButtonType stopButton = new ButtonType("Arrêter");
            recordingAlert.getButtonTypes().setAll(stopButton);
            
            isRecording = true;
            voiceButton.setText("⏹");
            voiceButton.setTooltip(new Tooltip("Arrêter l'enregistrement"));
            
            ByteArrayOutputStream audioBytes = new ByteArrayOutputStream();
            microphone.start();
            
            recordingThread = new Thread(() -> {
                byte[] buffer = new byte[1024];
                while (isRecording) {
                    int count = microphone.read(buffer, 0, buffer.length);
                    if (count > 0) {
                        audioBytes.write(buffer, 0, count);
                    }
                }
            });
            recordingThread.start();
            
            // Afficher l'alerte et attendre l'arrêt
            Optional<ButtonType> result = recordingAlert.showAndWait();
            if (result.isPresent() && result.get() == stopButton) {
                stopRecording();
                
                // Sauvegarder et envoyer l'audio
                try {
                    byte[] audioData = audioBytes.toByteArray();
                    if (audioData.length > 0) {
                        // Créer un fichier WAV temporaire
                        File tempAudioFile = File.createTempFile("voice_", ".wav", downloadFolder);
                        saveAsWav(audioData, tempAudioFile);
                        
                        // Calculer la durée
                        double duration = calculateAudioDuration(audioData, tempAudioFile.getName());
                        // Envoyer le fichier
                        processAndSendFile(tempAudioFile);
                        // Afficher la bulle audio (sera fait automatiquement par processAndSendFile)
                    } else {
                        showAlert("Aucun audio enregistré.", Alert.AlertType.INFORMATION);
                    }
                } catch (Exception e) {
                    showAlert("Erreur lors de l'enregistrement: " + e.getMessage(), Alert.AlertType.ERROR);
                }
            }
            
        } catch (LineUnavailableException e) {
            showAlert("Microphone non disponible: " + e.getMessage() + "\n\nUtilisez le bouton 📎 pour envoyer un fichier audio.", 
                     Alert.AlertType.WARNING);
        } catch (Exception e) {
            showAlert("Erreur lors de l'initialisation du microphone: " + e.getMessage(), Alert.AlertType.ERROR);
            e.printStackTrace();
        }
    }
    
    private void stopRecording() {
        isRecording = false;
        if (microphone != null && microphone.isOpen()) {
            microphone.stop();
            microphone.close();
        }
        voiceButton.setText("🎤");
        voiceButton.setTooltip(new Tooltip("Enregistrer un message vocal"));
    }
    
    private void saveAsWav(byte[] audioData, File outputFile) throws IOException {
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream()) {
            // En-tête WAV
            baos.write("RIFF".getBytes());
            baos.write(intToByteArray(36 + audioData.length), 0, 4);
            baos.write("WAVE".getBytes());
            baos.write("fmt ".getBytes());
            baos.write(intToByteArray(16), 0, 4); // Taille du format
            baos.write(shortToByteArray((short) 1), 0, 2); // Format PCM
            baos.write(shortToByteArray((short) audioFormat.getChannels()), 0, 2);
            baos.write(intToByteArray((int) audioFormat.getSampleRate()), 0, 4);
            baos.write(intToByteArray((int) (audioFormat.getSampleRate() * audioFormat.getFrameSize())), 0, 4);
            baos.write(shortToByteArray((short) audioFormat.getFrameSize()), 0, 2);
            baos.write(shortToByteArray((short) audioFormat.getSampleSizeInBits()), 0, 2);
            baos.write("data".getBytes());
            baos.write(intToByteArray(audioData.length), 0, 4);
            baos.write(audioData);
            
            try (FileOutputStream fos = new FileOutputStream(outputFile)) {
                fos.write(baos.toByteArray());
            }
        }
    }
    
    private byte[] intToByteArray(int value) {
        return new byte[] {
            (byte)(value & 0xFF),
            (byte)((value >> 8) & 0xFF),
            (byte)((value >> 16) & 0xFF),
            (byte)((value >> 24) & 0xFF)
        };
    }
    
    private byte[] shortToByteArray(short value) {
        return new byte[] {
            (byte)(value & 0xFF),
            (byte)((value >> 8) & 0xFF)
        };
    }

    private void clearChat() {
        Alert confirmAlert = new Alert(Alert.AlertType.CONFIRMATION);
        confirmAlert.setTitle("Effacer le chat");
        confirmAlert.setHeaderText("Voulez-vous effacer tous les messages ?");
        confirmAlert.setContentText("Cette action est irréversible.");
        
        Optional<ButtonType> result = confirmAlert.showAndWait();
        if (result.isPresent() && result.get() == ButtonType.OK) {
            Platform.runLater(() -> {
                chatContainer.getChildren().clear();
                addMessageBubble("Système", "Chat effacé", false);
            });
        }
    }

    private void showAlert(String message, Alert.AlertType type) {
        Alert alert = new Alert(type);
        alert.setContentText(message);
        alert.showAndWait();
    }

    public static void main(String[] args) {
        launch(args);
    }
}
