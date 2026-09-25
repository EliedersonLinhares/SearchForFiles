package com.esl.searchforfiles.service;

import com.esl.searchforfiles.database.DatabaseManager;
import com.esl.searchforfiles.localization.I18N;

import java.io.File;
import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;


/**
 * Serviço de sincronização automática do índice
 * Apenas sincroniza pastas que já foram indexadas
 */
public class SyncService implements I18N.LanguageChangeListener{

    private final DatabaseManager dbManager;
    private final SearchService searchService;
    private final ExecutorService virtualExecutor; // NOVO

    private boolean isFolderNotIndexed;

    public SyncService(DatabaseManager dbManager, SearchService searchService) {
        this.dbManager = dbManager;
        this.searchService = searchService;
        this.virtualExecutor = Executors.newVirtualThreadPerTaskExecutor(); // NOVO
        I18N.addLanguageChangeListener(this);
    }


    /**
     * Verifica se uma pasta está coberta pelo índice: ou ela mesma foi
     * indexada explicitamente, ou algum ancestral dela foi indexado
     * COM subpastas. Nunca infere isso a partir de file_index diretamente,
     * pois um path pode "casar" textualmente com arquivos de uma pasta
     * filha indexada de forma independente, sem que a própria pasta
     * tenha sido escolhida para indexação.
     */
    public boolean isFolderIndexed(String folderPath) throws SQLException {
        Path normalized = Paths.get(folderPath).toAbsolutePath().normalize();

        // 1. Match exato: esta pasta foi registrada diretamente (com ou sem subpastas)
        String exactSql = "SELECT 1 FROM indexed_folders WHERE path = ? LIMIT 1";
        try (PreparedStatement p = dbManager.getConn().prepareStatement(exactSql)) {
            p.setString(1, normalized.toString());
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) return true;
            }
        }

        // 2. Match por ancestral: algum ancestral foi indexado COM subpastas,
        //    e portanto cobre esta pasta legitimamente
        String ancestorSql = "SELECT path FROM indexed_folders WHERE include_subfolders = 1";
        try (Statement stmt = dbManager.getConn().createStatement();
             ResultSet rs = stmt.executeQuery(ancestorSql)) {
            while (rs.next()) {
                Path ancestor = Paths.get(rs.getString("path"));
                if (normalized.startsWith(ancestor)) {
                    return true;
                }
            }
        }

        // Nenhuma raiz indexada cobre esta pasta
        System.out.println("⚠️ Pasta não indexada: " + normalized);
        System.out.println("   Use 'Indexar' antes de buscar nesta pasta");
        return false;
    }

    /**
     * Sincroniza pasta com o índice
     * MODIFICADO: Valida se pasta foi indexada antes
     *
     * @param folderPath Caminho da pasta a sincronizar
     * @return Resultado da sincronização com estatísticas
     */
    public SyncResult synchronizeFolder(String folderPath) throws SQLException {
        return synchronizeFolder(folderPath, null);
    }

    public SyncResult synchronizeFolder(String folderPath, SyncLogListener logListener) throws SQLException {
        log(logListener, I18N.get("syncservice.synchronizeFolder.log1") + folderPath);

        if (!isFolderIndexed(folderPath)) {
            SyncResult result = new SyncResult(folderPath);
            result.setNotIndexed(true);
            return result;
        }

        String governingRoot = findGoverningIndexedRoot(folderPath);
        String syncTarget = governingRoot != null ? governingRoot : folderPath;

        if (!syncTarget.equals(folderPath)) {
            log(logListener, I18N.get("syncservice.synchronizeFolder.log2") + folderPath + I18N.get("syncservice.synchronizeFolder.log3")
                    + syncTarget + I18N.get("syncservice.synchronizeFolder.log4"));
        }

        boolean includeSubfolders = dbManager.getEffectiveIncludeSubfoldersPolicy(syncTarget);

        long startTime = System.currentTimeMillis();
        SyncResult result = new SyncResult(folderPath);

        try {
            log(logListener, I18N.get("syncservice.synchronizeFolder.log5"));
            Map<String, FileSnapshot> filesInSystem = scanFileSystem(folderPath, includeSubfolders);

            log(logListener, I18N.get("syncservice.synchronizeFolder.log6"));
            Map<String, FileSnapshot> filesInIndex = getIndexedFiles(folderPath, includeSubfolders);

            log(logListener, String.format(I18N.get("syncservice.synchronizeFolder.log7"),
                    filesInSystem.size(), filesInIndex.size()));

            result = compareAndSync(filesInSystem, filesInIndex, folderPath, logListener);

            if (result.hasChanges()) {
                searchService.clearCache();
                log(logListener, I18N.get("syncservice.synchronizeFolder.log8"));
            }

            result.setElapsedTime(System.currentTimeMillis() - startTime);
            log(logListener, result.toString());   // caixa "RESULTADO DA SINCRONIZAÇÃO"

        } catch (Exception e) {
            result.setError(e.getMessage());
            log(logListener, I18N.get("syncservice.synchronizeFolder.log9") + e.getMessage());
        }

        return result;
    }

    private void log(SyncLogListener listener, String message) {
        System.out.println(message);
        if (listener == null) {
            System.out.println("   [DEBUG] logListener é NULL");
        } else {
            listener.onLog(message);
        }
    }
    /**
     * Encontra a raiz própria (com registro explícito em indexed_folders,
     * include_subfolders=1) que cobre a pasta informada, se houver.
     * Retorna null se a própria pasta já é raiz, ou se não há cobertura.
     */
    private String findGoverningIndexedRoot(String folderPath) throws SQLException {
        String normalized = Paths.get(folderPath).toAbsolutePath().normalize().toString();

        // Se a própria pasta é raiz, não precisa redirecionar
        String exactSql = "SELECT 1 FROM indexed_folders WHERE path = ?";
        try (PreparedStatement p = dbManager.getConnection().prepareStatement(exactSql)) {
            p.setString(1, normalized);
            try (ResultSet rs = p.executeQuery()) {
                if (rs.next()) return null;
            }
        }

        Path target = Paths.get(normalized);
        String ancestorSql = "SELECT path FROM indexed_folders WHERE include_subfolders = 1";
        try (Statement stmt = dbManager.getConnection().createStatement();
             ResultSet rs = stmt.executeQuery(ancestorSql)) {
            while (rs.next()) {
                Path ancestor = Paths.get(rs.getString("path"));
                if (target.startsWith(ancestor)) return ancestor.toString();
            }
        }
        return null;
    }


    /**
     * Escaneia sistema de arquivos e cria snapshots
     */
    private Map<String, FileSnapshot> scanFileSystem(String folderPath, boolean includeSubfolders) throws IOException {
        Map<String, FileSnapshot> files = new HashMap<>();
        Path rootPath = Paths.get(folderPath);

        if (!Files.exists(rootPath) || !Files.isDirectory(rootPath)) {
            return files;
        }

        int maxDepth = includeSubfolders ? Integer.MAX_VALUE : 1;

        Files.walkFileTree(rootPath, EnumSet.noneOf(FileVisitOption.class), maxDepth,
                new SimpleFileVisitor<Path>() {
                    @Override
                    public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                        try {
                            String absolutePath = file.toAbsolutePath().toString();
                            files.put(absolutePath, new FileSnapshot(
                                    absolutePath, attrs.lastModifiedTime().toMillis(),
                                    attrs.size(), attrs.isDirectory()));
                        } catch (Exception ignored) {}
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                        // Não conta a própria raiz como "arquivo do disco"
                        if (!dir.equals(rootPath)) {
                            try {
                                String absolutePath = dir.toAbsolutePath().toString();
                                files.put(absolutePath, new FileSnapshot(
                                        absolutePath, attrs.lastModifiedTime().toMillis(), 0, true));
                            } catch (Exception ignored) {}
                        }
                        return FileVisitResult.CONTINUE;
                    }

                    @Override
                    public FileVisitResult visitFileFailed(Path file, IOException exc) {
                        return FileVisitResult.CONTINUE;
                    }
                });

        return files;
    }

    /**
     * Obtém arquivos indexados no banco de dados
     */
    private Map<String, FileSnapshot> getIndexedFiles(String folderPath, boolean includeSubfolders) throws SQLException {
        Map<String, FileSnapshot> files = new HashMap<>();

        String sql;
        String param;

        if (includeSubfolders) {
            // Mesma forma de caminho usada pelo scanFileSystem (toAbsolutePath)
            String base = Paths.get(folderPath).toAbsolutePath().toString();
            String prefix = base.endsWith(File.separator) ? base : base + File.separator;

            sql = "SELECT path, last_modified, size, is_directory FROM file_index "
                    + "WHERE path LIKE ? ESCAPE '!'";
            param = escapeLike(prefix) + "%";
        } else {
            sql = "SELECT path, last_modified, size, is_directory FROM file_index "
                    + "WHERE parent_path = ?";
            param = folderPath;
        }

        try (PreparedStatement pstmt = dbManager.getConnection().prepareStatement(sql)) {
            pstmt.setString(1, param);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    String path = rs.getString("path");
                    files.put(path, new FileSnapshot(
                            path, rs.getLong("last_modified"),
                            rs.getLong("size"), rs.getBoolean("is_directory")));
                }
            }
        }
        return files;
    }

    private static String escapeLike(String s) {
        return s.replace("!", "!!").replace("%", "!%").replace("_", "!_");
    }

    /**
     * Compara e sincroniza diferenças
     */
    private SyncResult compareAndSync(Map<String, FileSnapshot> systemFiles,
                                      Map<String, FileSnapshot> indexFiles,
                                      String folderPath,
                                      SyncLogListener logListener) throws Exception {

        SyncResult result = new SyncResult(folderPath);
        AtomicInteger added = new AtomicInteger(0);
        AtomicInteger updated = new AtomicInteger(0);
        AtomicInteger deleted = new AtomicInteger(0);

        // ── Fase 1: classificar (rápido, em memória) ──────────────
        List<String> toAdd = new ArrayList<>();
        List<String> toUpdate = new ArrayList<>();
        List<String> toDelete = new ArrayList<>();

        for (Map.Entry<String, FileSnapshot> entry : systemFiles.entrySet()) {
            FileSnapshot indexedFile = indexFiles.get(entry.getKey());
            if (indexedFile == null) {
                toAdd.add(entry.getKey());
            } else if (entry.getValue().isModified(indexedFile)) {
                toUpdate.add(entry.getKey());
            }
        }
        for (String indexedPath : indexFiles.keySet()) {
            if (!systemFiles.containsKey(indexedPath)) {
                toDelete.add(indexedPath);
            }
        }

        if (logListener != null && !(toAdd.isEmpty() && toUpdate.isEmpty() && toDelete.isEmpty())) {
            logListener.onChangesDetected(toAdd.size(), toUpdate.size(), toDelete.size());
        }

        // ── Fase 2: aplicar ───────────────────────────────────────
        List<CompletableFuture<Void>> futures = new ArrayList<>();

        for (String path : toAdd) {
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    indexNewFile(path, logListener);
                    added.incrementAndGet();
                    result.addNewFile(path);
                } catch (Exception e) {
                    System.err.println("⚠️ Erro ao indexar novo arquivo: " + e.getMessage());
                }
            }, virtualExecutor));
        }
        for (String path : toUpdate) {
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    reindexFile(path, logListener);
                    updated.incrementAndGet();
                    result.addModifiedFile(path);
                } catch (Exception e) {
                    System.err.println("⚠️ Erro ao reindexar arquivo: " + e.getMessage());
                }
            }, virtualExecutor));
        }
        for (String path : toDelete) {
            futures.add(CompletableFuture.runAsync(() -> {
                try {
                    deleteFromIndex(path, logListener);
                    deleted.incrementAndGet();
                    result.addDeletedFile(path);
                } catch (Exception e) {
                    System.err.println("⚠️ Erro ao remover do índice: " + e.getMessage());
                }
            }, virtualExecutor));
        }

        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();

        result.setAdded(added.get());
        result.setUpdated(updated.get());
        result.setDeleted(deleted.get());
        return result;
    }

    /**
     * Indexa arquivo novo
     */
    private void indexNewFile(String path, SyncLogListener logListener) throws Exception {
        Path filePath = Paths.get(path);
        if (Files.exists(filePath)) {
            BasicFileAttributes attrs = Files.readAttributes(filePath, BasicFileAttributes.class);
            dbManager.indexFile(filePath, attrs);
            log(logListener, I18N.get("syncservice.synchronizeFolder.log10") + getFileName(path));
        }
    }

    private void reindexFile(String path, SyncLogListener logListener) throws Exception {
        Path filePath = Paths.get(path);
        if (Files.exists(filePath)) {
            BasicFileAttributes attrs = Files.readAttributes(filePath, BasicFileAttributes.class);
            dbManager.indexFile(filePath, attrs);
            log(logListener, I18N.get("syncservice.synchronizeFolder.log11") + getFileName(path));
        }
    }

    private void deleteFromIndex(String path, SyncLogListener logListener) throws SQLException {
        dbManager.deleteFile(path);
        log(logListener, I18N.get("syncservice.synchronizeFolder.log12") + getFileName(path));
    }

    /**
     * Extrai nome do arquivo do caminho completo
     */
    private String getFileName(String path) {
        Path p = Paths.get(path);
        Path fileName = p.getFileName();
        return fileName != null ? fileName.toString() : path;
    }

    /**
     * Verifica se pasta precisa de sincronização (rápido)
     * MODIFICADO: Valida se pasta foi indexada
     *
     * @param folderPath Pasta a verificar
     * @return true se precisa sincronizar, false caso contrário
     */
    public boolean needsSync(String folderPath) throws SQLException {
        if (!isFolderIndexed(folderPath)) {
            return false;
        }

        Boolean policy;
        try {
            policy = dbManager.getIncludeSubfoldersPolicy(folderPath);
        } catch (SQLException e) {
            return false;
        }
        boolean includeSubfolders = Boolean.TRUE.equals(policy);

        try {
            Map<String, FileSnapshot> disk = scanFileSystem(folderPath, includeSubfolders);
            Map<String, FileSnapshot> index = getIndexedFiles(folderPath, includeSubfolders);

            int diff = Math.abs(disk.size() - index.size());
            return diff > 0;

        } catch (Exception e) {
            System.err.println("⚠️ Erro ao verificar sincronização: " + e.getMessage());
            return false;
        }
    }

    // ========================================================================
    // CLASSES AUXILIARES
    // ========================================================================

    /**
     * Snapshot de um arquivo em um momento específico
     */
    private static class FileSnapshot {
        private final String path;
        private final long lastModified;
        private final long size;
        private final boolean isDirectory;

        public FileSnapshot(String path, long lastModified, long size, boolean isDirectory) {
            this.path = path;
            this.lastModified = lastModified;
            this.size = size;
            this.isDirectory = isDirectory;
        }

        public boolean isModified(FileSnapshot other) {
            if (isDirectory) {
                return false;
            }
            return this.lastModified != other.lastModified ||
                    this.size != other.size;
        }
    }

    /**
     * Resultado da sincronização
     * MODIFICADO: Adiciona flag notIndexed
     */
    public static class SyncResult {
        private final String folderPath;
        private int added = 0;
        private int updated = 0;
        private int deleted = 0;
        private long elapsedTime = 0;
        private String error = null;
        private boolean notIndexed = false; // NOVO

        private List<String> newFiles = new ArrayList<>();
        private List<String> modifiedFiles = new ArrayList<>();
        private List<String> deletedFiles = new ArrayList<>();

        public SyncResult(String folderPath) {
            this.folderPath = folderPath;
        }

        public void setAdded(int added) { this.added = added; }
        public void setUpdated(int updated) { this.updated = updated; }
        public void setDeleted(int deleted) { this.deleted = deleted; }
        public void setElapsedTime(long elapsed) { this.elapsedTime = elapsed; }
        public void setError(String error) { this.error = error; }
        public void setNotIndexed(boolean notIndexed) { this.notIndexed = notIndexed; } // NOVO

        public void addNewFile(String path) { newFiles.add(path); }
        public void addModifiedFile(String path) { modifiedFiles.add(path); }
        public void addDeletedFile(String path) { deletedFiles.add(path); }

        public int getAdded() { return added; }
        public int getUpdated() { return updated; }
        public int getDeleted() { return deleted; }
        public long getElapsedTime() { return elapsedTime; }
        public boolean isNotIndexed() { return notIndexed; } // NOVO

        public boolean hasChanges() {
            return added > 0 || updated > 0 || deleted > 0;
        }

        public boolean hasError() {
            return error != null;
        }

        /**
         * Retorna resumo do resultado
         * MODIFICADO: Trata caso de pasta não indexada
         */
        public String getSummary() {
            if (notIndexed) {
                return I18N.get("syncResult.getSummary1");
            }

            if (hasError()) {
                return I18N.get("syncResult.getSummary2") + error;
            }

            if (!hasChanges()) {
                return I18N.get("syncResult.getSummary3");
            }

            return String.format(I18N.get("syncResult.getSummary4"),
                    added, updated, deleted);
        }

        @Override
        public String toString() {
            if (notIndexed) {
                return I18N.get("syncResult.toString1") +
                        I18N.get("syncResult.toString2");
            }

            StringBuilder sb = new StringBuilder();
            sb.append("\n╔════════════════════════════════════════════════════════════╗\n");
            sb.append(I18N.get("syncResult.toString3"));
            sb.append("╚════════════════════════════════════════════════════════════╝\n");
            sb.append(String.format(I18N.get("syncResult.toString4"), folderPath));
            sb.append(String.format(I18N.get("syncResult.toString5"), added));
            sb.append(String.format(I18N.get("syncResult.toString6"), updated));
            sb.append(String.format(I18N.get("syncResult.toString7"), deleted));
            sb.append(String.format(I18N.get("syncResult.toString8"), elapsedTime));

            if (!hasChanges()) {
                sb.append(I18N.get("syncResult.toString9"));
            } else {
                sb.append(String.format(I18N.get("syncResult.toString10"), added + updated + deleted));
            }

            return sb.toString();
        }
    }

    public void removeFolder(String folderPath) throws SQLException {
        boolean includeSubfolders = dbManager.getIncludeSubfoldersPolicy(folderPath);
        int removed = dbManager.removeIndexedFolder(folderPath, includeSubfolders);
        searchService.clearCache(); // importante: cache pode ter resultados da pasta removida
        System.out.println("Pasta removida: " + removed + " arquivos");
    }

    public void shutdown() { // NOVO
        virtualExecutor.shutdown();
    }

    public boolean isFolderNotIndexed() {
        return isFolderNotIndexed;
    }

    @FunctionalInterface
    public interface SyncLogListener {
        void onLog(String message);

        /** Chamado uma única vez, antes de aplicar as mudanças, e só se houver alguma. */
        default void onChangesDetected(int toAdd, int toUpdate, int toDelete) {}
    }

    @Override
    public void onLanguageChanged(Locale newLocale) {

    }
}
