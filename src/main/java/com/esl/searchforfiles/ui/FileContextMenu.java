package com.esl.searchforfiles.ui;

import com.esl.searchforfiles.cache.thumbnail.ThumbnailCacheManager;
import com.esl.searchforfiles.compressedFiles.CompressedWorker;
import com.esl.searchforfiles.configuration.UIConfig;
import com.esl.searchforfiles.database.DatabaseManager;
import com.esl.searchforfiles.localization.I18N;
import com.esl.searchforfiles.model.FileInfo;
import com.esl.searchforfiles.preview.imageViewer.ImageViewerFrame;
import com.esl.searchforfiles.service.FavoritesService;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.StringSelection;
import java.awt.event.ActionListener;
import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/**
 * Menu de contexto (botão direito) para arquivos
 */
public class FileContextMenu extends JPopupMenu {

    private final File file;
    private final FileInfo fileInfo;
    private final Component parent;
    private final DatabaseManager dbManager;
    private final FileItemPanel itemPanel;
    private final FolderNavigationListener folderNavListener;
    private final FileExplorerSwing fileExplorerSwing;
    private final FavoritesService favoritesService;
    private final ThumbnailCacheManager cacheManager;

    private JMenuItem rarItem;

    public FileContextMenu(File file, FileInfo fileInfo, Component parent, DatabaseManager dbManager,
                           FileItemPanel itemPanel, FolderNavigationListener folderNavListener,
                           FileExplorerSwing fileExplorerSwing, FavoritesService favoritesService) {
        this.file = file;
        this.fileInfo = fileInfo;
        this.parent = parent;
        this.dbManager = dbManager;
        this.itemPanel = itemPanel;
        this.folderNavListener = folderNavListener;
        this.fileExplorerSwing = fileExplorerSwing;
        this.favoritesService = favoritesService;
        this.cacheManager = FileItemPanel.getThumbnailCacheManager();

        setFont(UIConfig.FONT_DEFAULT);
        createMenuItems();
    }

    private void createMenuItems() {

        if (fileInfo.getExtension().contains("zip") || fileInfo.getExtension().contains("rar")) {
            rarItem = new JMenuItem(I18N.get("fileContextMenu.menuItem.rarItem"));
            rarItem.addActionListener(e -> {
                CompressedWorker worker = new CompressedWorker(fileExplorerSwing, file);
                worker.execute();
            });
            add(rarItem);
        }

        if (fileInfo.isDirectory()) {
            JMenuItem enterItem = new JMenuItem(I18N.get("fileContextMenu.menuItem.enterFolder"));
            enterItem.addActionListener(e -> {
                if (folderNavListener != null)
                    folderNavListener.onNavigateTo(file.getAbsolutePath());
            });
            add(enterItem);
        } else {
            JMenuItem openItem = new JMenuItem(I18N.get("fileContextMenu.menuItem.open"));
            openItem.addActionListener(e -> openFile());
            add(openItem);
        }

        JMenuItem openExplorerItem = new JMenuItem(I18N.get("fileContextMenu.menuItem.openExplorer"));
        openExplorerItem.addActionListener(e -> openFolder());
        add(openExplorerItem);

        if (!fileInfo.isDirectory()) {
            add(createRatingSubmenu());
            JMenuItem tagsItem = new JMenuItem(I18N.get("fileContextMenu.menuItem.manageTags"));
            tagsItem.addActionListener(e -> openTagDialog());
            add(tagsItem);
            addSeparator();
        }

        addSeparator();

        add(makeItem(I18N.get("fileContextMenu.menuItem.properties"), null, e -> showProperties()));
        add(makeItem(I18N.get("fileContextMenu.menuItem.copyName"), null, e -> copyFileName()));
        add(makeItem(I18N.get("fileContextMenu.menuItem.copyFullPath"), null, e -> copyFullPath()));
    }

    private JMenu createRatingSubmenu() {
        JMenu menu = new JMenu(I18N.get("fileContextMenu.rating.menu"));

        int current = fileInfo.getRating();

        String[] keys = {
                "fileContextMenu.rating.none",
                "fileContextMenu.rating.1", "fileContextMenu.rating.2",
                "fileContextMenu.rating.3", "fileContextMenu.rating.4", "fileContextMenu.rating.5"
        };
        for (int stars = 0; stars <= 5; stars++) {
            final int value = stars;
            String label = I18N.get(keys[stars]);
            JMenuItem item = new JMenuItem(label);
            if (value == current) {
                item.setFont(item.getFont().deriveFont(Font.BOLD));
                item.setText("✓ " + label);
            }
            item.addActionListener(e -> setRating(value));
            menu.add(item);
        }
        return menu;
    }

    private void setRating(int stars) {
        try {
            dbManager.setRating(fileInfo.getPath(), stars);
            fileInfo.setRating(stars);
            itemPanel.updateRatingOverlay(stars);
        } catch (SQLException ex) {
            JOptionPane.showMessageDialog(parent,
                    I18N.get("fileContextMenu.error.saveRating") + " " + ex.getMessage(),
                    I18N.get("fileContextMenu.dialog.errorTitle"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openTagDialog() {
        TagManagerDialog dialog =
                new TagManagerDialog((Frame) SwingUtilities.getWindowAncestor(parent),
                        fileInfo, dbManager);
        dialog.setVisible(true);
    }

    private void copyFileName() {
        StringSelection stringSelection = new StringSelection(fileInfo.getName());
        transferAction(stringSelection);
    }

    private void copyFullPath() {
        StringSelection stringSelection = new StringSelection(fileInfo.getPath());
        transferAction(stringSelection);
    }

    private void transferAction(StringSelection stringSelection) {
        Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
        clipboard.setContents(stringSelection, null);
        JOptionPane.showMessageDialog(this, I18N.get("fileContextMenu.dialog.copiedSuccess"));
    }

    private JMenuItem makeItem(String text, Icon icon, ActionListener al) {
        JMenuItem item = new JMenuItem(text);
        if (icon != null) item.setIcon(icon);
        item.addActionListener(al);
        return item;
    }

    private boolean isImageFile(File file) {
        String name = file.getName().toLowerCase();
        return name.endsWith(".jpg") || name.endsWith(".jpeg") ||
                name.endsWith(".bmp") || name.endsWith(".tiff") ||
                name.endsWith(".tif") || name.endsWith(".webp") ||
                name.endsWith(".gif") || name.endsWith(".tga") ||
                name.endsWith(".ppm") || name.endsWith(".pgm") ||
                name.endsWith(".pbm") || name.endsWith(".hdr") ||
                name.endsWith(".exr") || name.endsWith(".heic") ||
                name.endsWith(".heif") || name.endsWith(".avif") ||
                name.endsWith(".jxl") || name.endsWith(".dds") ||
                name.endsWith(".pcx") || name.endsWith(".sgi") ||
                name.endsWith(".jp2") || name.endsWith(".j2k") ||
                name.endsWith(".ico");
    }

    private boolean isVideoFile(File file) {
        String name = file.getName().toLowerCase();
        return name.endsWith(".mp4") || name.endsWith(".avi") ||
                name.endsWith(".mkv") || name.endsWith(".mov") ||
                name.endsWith(".wmv") || name.endsWith(".flv") ||
                name.endsWith(".webm") || name.endsWith(".m4v");
    }

    private void openFile() {
        try {
            if (isImageFile(file)) {
                new ImageViewerFrame(fileExplorerSwing, file);
            } else {
                Desktop.getDesktop().open(file);
            }
        } catch (IOException e) {
            JOptionPane.showMessageDialog(parent,
                    I18N.get("fileContextMenu.error.openFile") + " " + e.getMessage(),
                    I18N.get("fileContextMenu.dialog.errorTitle"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openFolder() {
        try {
            Desktop.getDesktop().open(file.getParentFile());
        } catch (IOException e) {
            JOptionPane.showMessageDialog(parent,
                    I18N.get("fileContextMenu.error.openFolder") + " " + e.getMessage(),
                    I18N.get("fileContextMenu.dialog.errorTitle"), JOptionPane.ERROR_MESSAGE);
        }
    }

    private void showProperties() {
        LocalDateTime ldt = Instant.ofEpochMilli(fileInfo.getLastModified())
                .atZone(ZoneId.systemDefault())
                .toLocalDateTime();

        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm:ss");

        String message = I18N.get("fileContextMenu.properties.template").formatted(
                fileInfo.getName(),
                fileInfo.getPath(),
                fileInfo.getFileType(),
                fileInfo.getExtension(),
                fileInfo.getSize() / (1024.0 * 1024.0),
                fileInfo.getSize() / 1024.0,
                ldt.format(formatter),
                fileInfo.isDirectory() ? I18N.get("fileContextMenu.properties.yes") : I18N.get("fileContextMenu.properties.no")
        );

        JOptionPane.showMessageDialog(parent, message,
                I18N.get("fileContextMenu.properties.dialogTitle") + " - " + fileInfo.getName(),
                JOptionPane.INFORMATION_MESSAGE);
    }

    public interface FolderNavigationListener {
        void onNavigateTo(String path);
    }
}