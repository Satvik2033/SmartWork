package com.smartwork.erp;

import com.smartwork.erp.dao.file.FileRepositories;
import com.smartwork.erp.service.ErpService;
import com.smartwork.erp.web.ApiServer;

import java.nio.file.Path;
import java.util.logging.Logger;

public final class Application {
    private static final Logger LOGGER = Logger.getLogger(Application.class.getName());

    private Application() {
    }

    public static void main(String[] args) throws Exception {
        Path dataDirectory = Path.of(System.getenv().getOrDefault("DATA_DIR", "data"));
        int port = Integer.parseInt(System.getenv().getOrDefault("PORT", "8080"));
        String adminEmail = System.getenv().getOrDefault("ADMIN_EMAIL", "admin@smartwork.local");
        String adminPassword = System.getenv().getOrDefault("ADMIN_PASSWORD", "ChangeMe123!");

        ErpService service = new ErpService(FileRepositories.open(dataDirectory));
        service.initializeAdmin(adminEmail, adminPassword);
        ApiServer server = new ApiServer(service, Path.of("."), port);
        Runtime.getRuntime().addShutdownHook(new Thread(server::stop));
        server.start();
        LOGGER.info("SmartWork ERP listening on http://localhost:" + port);
    }
}
