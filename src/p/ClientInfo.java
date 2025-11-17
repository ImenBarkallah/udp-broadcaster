package p;

import java.net.SocketAddress;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;

public class ClientInfo {
    private String username;
    private SocketAddress address;
    private LocalDateTime connectionTime;
    
    public ClientInfo(String username, SocketAddress address) {
        this.username = username;
        this.address = address;
        this.connectionTime = LocalDateTime.now();
    }
    
    public String getUsername() {
        return username;
    }
    
    public SocketAddress getAddress() {
        return address;
    }
    
    public LocalDateTime getConnectionTime() {
        return connectionTime;
    }
    
    public String getFormattedTime() {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("HH:mm:ss");
        return connectionTime.format(formatter);
    }
    
    public String getFormattedDate() {
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");
        return connectionTime.format(formatter);
    }
    
    @Override
    public String toString() {
        return username;
    }
}

