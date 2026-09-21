package com.esl.searchforfiles.preview.model3DViewer;


import com.esl.searchforfiles.configuration.UIConfig;
import com.esl.searchforfiles.localization.I18N;
import com.jme3.math.ColorRGBA;
import com.jme3.system.AppSettings;
import com.jme3.system.JmeCanvasContext;

import javax.swing.*;
import java.awt.*;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.awt.image.BufferedImage;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.RenderingHints;
import java.awt.BasicStroke;
import java.util.Locale;

public class Obj3DViewerFrame extends JFrame implements I18N.LanguageChangeListener {

    private final Obj3DApp app;
    private final Canvas jmeCanvas;
    private final ScreenshotManager screenshotManager;

    // Toolbar
    private final JToggleButton btnToolOrbit;
    private final JToggleButton btnToolZoom;
    private final JToggleButton btnToolPan;
    private JButton btnQuickReset;

    // Status bar
    private final JLabel lblModelInfo;
    private final JLabel lblHint;

    // Menu bar (referências guardadas para poder retraduzir)
    private JMenu menuArquivo, menuCamera, menuIluminacao, menuRenderizacao, subEstilo, subPen;
    private JMenuItem itemLocateTextures, itemScreenshot, itemResetCamera, itemResetLight, itemBgColor;
    private JLabel lblKeyLightRowLabel, lblFillLightRowLabel, lblCreaseAngleRowLabel, lblOutlineThicknessRowLabel;

    // Menu - Câmera
    private JRadioButtonMenuItem[] cameraViewItems;

    // Menu - Renderização / Estilo
    private JRadioButtonMenuItem[] styleItems;
    private JCheckBoxMenuItem chkWireframe;
    private JCheckBoxMenuItem chkGrid;

    // Menu - Iluminação
    private JCheckBoxMenuItem chkShowLightGizmo;
    private JCheckBoxMenuItem chkFillLight;
    private JSlider keyLightSlider;
    private JSlider fillLightSlider;
    private JLabel lblKeyLightValue;
    private JLabel lblFillLightValue;

    // Menu - Pen (crease/outline)
    private JSlider creaseAngleSlider;
    private JSlider outlineThicknessSlider;
    private JLabel lblCreaseAngleValue;
    private JLabel lblOutlineThicknessValue;

    // ── NOVO: chaves i18n em vez de texto fixo ──────────────────────
    private static final String[] VIEW_KEYS = {
            "obj3DViewer.view.free", "obj3DViewer.view.front", "obj3DViewer.view.back",
            "obj3DViewer.view.top", "obj3DViewer.view.bottom",
            "obj3DViewer.view.left", "obj3DViewer.view.right"
    };
    private static final Obj3DApp.CameraMode[] VIEW_MODES = {
            Obj3DApp.CameraMode.FREE, Obj3DApp.CameraMode.FRONT, Obj3DApp.CameraMode.BACK,
            Obj3DApp.CameraMode.TOP, Obj3DApp.CameraMode.BOTTOM,
            Obj3DApp.CameraMode.LEFT, Obj3DApp.CameraMode.RIGHT
    };

    private static final String[] STYLE_KEYS = {
            "obj3DViewer.style.flatGray", "obj3DViewer.style.originalMaterial",
            "obj3DViewer.style.pen", "obj3DViewer.style.monochrome"
    };
    private static final Obj3DApp.RenderStyle[] STYLE_VALUES = {
            Obj3DApp.RenderStyle.FLAT_GRAY, Obj3DApp.RenderStyle.ORIGINAL_MATERIAL,
            Obj3DApp.RenderStyle.PEN, Obj3DApp.RenderStyle.MONOCHROME
    };

    // Resolução: só o primeiro item ("Viewport (atual)") precisa de tradução
    private static final String[] RESOLUTION_FIXED_LABELS = {
            null, // índice 0 é especial — resolvido via I18N.get em runtime
            "640×480", "800×600", "1024×768",
            "1280×960", "1600×1200", "2048×1536", "2560×1920", "3200×2400"
    };
    private static final int[][] RESOLUTION_VALUES = {
            null,
            {640, 480}, {800, 600}, {1024, 768},
            {1280, 960}, {1600, 1200}, {2048, 1536}, {2560, 1920}, {3200, 2400}
    };
    private final JComboBox<String> resolutionCombo = new JComboBox<>();

    private boolean syncingCameraMenu = false;
    private File currentObjFile;

    private final GroupVisibilityPanel groupVisibilityPanel;
    private final MaterialsPanel materialsPanel;
    private final JSplitPane leftSplit;
    private final JSplitPane mainSplit;

    // ── NOVO: estado para reconstrução de textos dinâmicos ──────────
    private enum TitleState { LOADING, LOADED, ERROR }
    private TitleState titleState = TitleState.LOADING;

    private enum ModelInfoState { NONE, LOADING, LOADED, ERROR, RELOADING_TEXTURES, RELOAD_ERROR }
    private ModelInfoState modelInfoState = ModelInfoState.NONE;
    private int lastTriangleCount;
    private double lastFileSizeMB;
    private String lastTextureFolderName;

    public Obj3DViewerFrame(Window owner, File objFile) {
        this.currentObjFile = objFile;
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout());
        setIconImages(UIConfig.IconsConfig(this));

        if (owner != null) owner.setEnabled(false);

        // ── Canvas jMonkeyEngine ──
        AppSettings settings = new AppSettings(true);
        settings.setWidth(900);
        settings.setHeight(650);
        settings.setSamples(4);
        settings.setGammaCorrection(false);

        app = new Obj3DApp();
        app.setSettings(settings);
        app.setShowSettings(false);
        app.setPauseOnLostFocus(false);
        app.createCanvas();

        screenshotManager = new ScreenshotManager(app);

        JmeCanvasContext ctx = (JmeCanvasContext) app.getContext();
        jmeCanvas = ctx.getCanvas();
        jmeCanvas.setMinimumSize(new Dimension(200, 150));

        app.startCanvas();

        JPanel canvasHolder = new JPanel(new BorderLayout());
        canvasHolder.add(jmeCanvas, BorderLayout.CENTER);

        // ── Painel esquerdo ──
        groupVisibilityPanel = new GroupVisibilityPanel(app);
        materialsPanel = new MaterialsPanel(app);

        leftSplit = new JSplitPane(JSplitPane.VERTICAL_SPLIT, groupVisibilityPanel, materialsPanel);
        leftSplit.setResizeWeight(0.6);
        leftSplit.setContinuousLayout(true);
        leftSplit.setOneTouchExpandable(true);

        mainSplit = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, canvasHolder, leftSplit);
        mainSplit.setResizeWeight(0.75);
        mainSplit.setContinuousLayout(true);
        mainSplit.setOneTouchExpandable(true);
        mainSplit.setDividerLocation(940);

        add(mainSplit, BorderLayout.CENTER);

        // ── Toolbar ──
        btnToolOrbit = new JToggleButton(I18N.get("obj3DViewer.tool.orbit"), true);
        btnToolZoom = new JToggleButton(I18N.get("obj3DViewer.tool.zoom"), false);
        btnToolPan = new JToggleButton(I18N.get("obj3DViewer.tool.pan"), false);
        ButtonGroup toolGroup = new ButtonGroup();
        toolGroup.add(btnToolOrbit);
        toolGroup.add(btnToolZoom);
        toolGroup.add(btnToolPan);
        for (AbstractButton b : new AbstractButton[]{btnToolOrbit, btnToolZoom, btnToolPan}) {
            b.setFont(UIConfig.FONT_DEFAULT);
            b.setFocusable(false);
        }

        JToolBar toolBar = new JToolBar();
        toolBar.setFloatable(false);
        toolBar.setRollover(true);
        toolBar.add(btnToolOrbit);
        toolBar.add(btnToolZoom);
        toolBar.add(btnToolPan);
        toolBar.addSeparator();
        btnQuickReset = new JButton(I18N.get("obj3DViewer.resetCamera"));
        btnQuickReset.setFocusable(false);
        btnQuickReset.addActionListener(e -> app.resetCamera());
        toolBar.add(btnQuickReset);

        // ── Menu bar ──
        setJMenuBar(buildMenuBar());

        JPanel northPanel = new JPanel(new BorderLayout());
        northPanel.add(toolBar, BorderLayout.NORTH);
        add(northPanel, BorderLayout.NORTH);

        // ── Status bar ──
        lblModelInfo = new JLabel("");
        lblModelInfo.setForeground(Color.GRAY);
        lblModelInfo.setFont(UIConfig.FONT_SMALL);

        lblHint = new JLabel(I18N.get("obj3DViewer.hint"));
        lblHint.setFont(UIConfig.FONT_SMALL);
        lblHint.setForeground(Color.GRAY);

        JPanel statusBar = new JPanel(new BorderLayout());
        statusBar.setBorder(BorderFactory.createEmptyBorder(4, 8, 4, 8));
        statusBar.add(lblHint, BorderLayout.WEST);
        statusBar.add(lblModelInfo, BorderLayout.EAST);
        add(statusBar, BorderLayout.SOUTH);

        setupListeners();

        setMinimumSize(new Dimension(1400, 750));
        setSize(1400, 750);
        setLocationRelativeTo(null);

        SwingUtilities.invokeLater(() -> loadModel(currentObjFile));

        rebuildTitle(); // aplica título inicial traduzido
        setVisible(true);

        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                app.stop();
                if (owner != null) {
                    owner.setEnabled(true);
                    owner.toFront();
                }
            }
        });

        I18N.addLanguageChangeListener(this);
    }

    // ──────────────────────────────────────────────────────────
    // Construção da barra de menus
    // ──────────────────────────────────────────────────────────
    private JMenuBar buildMenuBar() {
        JMenuBar menuBar = new JMenuBar();

        menuBar.add(buildArquivoMenu());
        menuBar.add(buildCameraMenu());
        menuBar.add(buildIluminacaoMenu());
        menuBar.add(buildRenderizacaoMenu());

        return menuBar;
    }

    private JMenu buildArquivoMenu() {
        menuArquivo = new JMenu(I18N.get("obj3DViewer.menu.file"));

        itemLocateTextures = new JMenuItem(I18N.get("obj3DViewer.menu.file.locateTextures"));
        itemLocateTextures.addActionListener(e -> locateTextures());

        itemScreenshot = new JMenuItem(I18N.get("obj3DViewer.menu.file.screenshot"));
        itemScreenshot.addActionListener(e -> showScreenshotDialog());

        menuArquivo.add(itemLocateTextures);
        menuArquivo.add(itemScreenshot);
        return menuArquivo;
    }

    private JMenu buildCameraMenu() {
        menuCamera = new JMenu(I18N.get("obj3DViewer.menu.camera"));

        itemResetCamera = new JMenuItem(I18N.get("obj3DViewer.resetCamera"));
        itemResetCamera.addActionListener(e -> app.resetCamera());
        menuCamera.add(itemResetCamera);
        menuCamera.addSeparator();

        ButtonGroup group = new ButtonGroup();
        cameraViewItems = new JRadioButtonMenuItem[VIEW_KEYS.length];
        for (int i = 0; i < VIEW_KEYS.length; i++) {
            int index = i;
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(I18N.get(VIEW_KEYS[i]), i == 0);
            item.addActionListener(e -> {
                if (syncingCameraMenu) return;
                app.setCameraMode(VIEW_MODES[index]);
            });
            group.add(item);
            menuCamera.add(item);
            cameraViewItems[i] = item;
        }

        app.setOnCameraModeChanged(mode -> SwingUtilities.invokeLater(() -> {
            for (int i = 0; i < VIEW_MODES.length; i++) {
                if (VIEW_MODES[i] == mode) {
                    syncingCameraMenu = true;
                    cameraViewItems[i].setSelected(true);
                    syncingCameraMenu = false;
                    break;
                }
            }
        }));

        return menuCamera;
    }

    private JMenu buildIluminacaoMenu() {
        menuIluminacao = new JMenu(I18N.get("obj3DViewer.menu.lighting"));

        itemResetLight = new JMenuItem(I18N.get("obj3DViewer.menu.lighting.resetLight"));
        itemResetLight.addActionListener(e -> app.resetLight());
        menuIluminacao.add(itemResetLight);

        chkShowLightGizmo = new JCheckBoxMenuItem(I18N.get("obj3DViewer.menu.lighting.showGizmo"), false);
        chkShowLightGizmo.addActionListener(e -> app.setLightGizmoVisible(chkShowLightGizmo.isSelected()));
        menuIluminacao.add(chkShowLightGizmo);

        chkFillLight = new JCheckBoxMenuItem(I18N.get("obj3DViewer.menu.lighting.fillLight"), true);
        chkFillLight.addActionListener(e -> app.setFillLightEnabled(chkFillLight.isSelected()));
        menuIluminacao.add(chkFillLight);

        menuIluminacao.addSeparator();

        keyLightSlider = new JSlider(0, 300, 110);
        lblKeyLightValue = new JLabel("1.10");
        lblKeyLightRowLabel = new JLabel();
        menuIluminacao.add(buildSliderMenuPanel(lblKeyLightRowLabel,
                "obj3DViewer.menu.lighting.keyLight", keyLightSlider, lblKeyLightValue));

        fillLightSlider = new JSlider(0, 150, 35);
        lblFillLightValue = new JLabel("0.35");
        lblFillLightRowLabel = new JLabel();
        menuIluminacao.add(buildSliderMenuPanel(lblFillLightRowLabel,
                "obj3DViewer.menu.lighting.fillLightSlider", fillLightSlider, lblFillLightValue));

        return menuIluminacao;
    }

    private JMenu buildRenderizacaoMenu() {
        menuRenderizacao = new JMenu(I18N.get("obj3DViewer.menu.render"));

        subEstilo = new JMenu(I18N.get("obj3DViewer.menu.render.style"));
        ButtonGroup styleGroup = new ButtonGroup();
        styleItems = new JRadioButtonMenuItem[STYLE_KEYS.length];
        for (int i = 0; i < STYLE_KEYS.length; i++) {
            int idx = i;
            JRadioButtonMenuItem item = new JRadioButtonMenuItem(I18N.get(STYLE_KEYS[i]), i == 0);
            item.addActionListener(e -> app.setRenderStyle(STYLE_VALUES[idx]));
            styleGroup.add(item);
            subEstilo.add(item);
            styleItems[i] = item;
        }
        menuRenderizacao.add(subEstilo);

        menuRenderizacao.addSeparator();

        chkWireframe = new JCheckBoxMenuItem(I18N.get("obj3DViewer.menu.render.wireframe"), false);
        chkWireframe.addActionListener(e -> app.toggleWireframe());
        menuRenderizacao.add(chkWireframe);

        chkGrid = new JCheckBoxMenuItem(I18N.get("obj3DViewer.menu.render.grid"), true);
        chkGrid.addActionListener(e -> app.setGridVisible(chkGrid.isSelected()));
        menuRenderizacao.add(chkGrid);

        itemBgColor = new JMenuItem(I18N.get("obj3DViewer.menu.render.bgColor"));
        itemBgColor.addActionListener(e -> chooseBackgroundColor());
        menuRenderizacao.add(itemBgColor);

        menuRenderizacao.addSeparator();

        subPen = new JMenu(I18N.get("obj3DViewer.menu.render.pen"));
        creaseAngleSlider = new JSlider(1, 90, 19);
        lblCreaseAngleValue = new JLabel("35°");
        lblCreaseAngleRowLabel = new JLabel();
        subPen.add(buildSliderMenuPanel(lblCreaseAngleRowLabel,
                "obj3DViewer.menu.render.pen.creaseAngle", creaseAngleSlider, lblCreaseAngleValue));

        outlineThicknessSlider = new JSlider(0, 50, 2);
        lblOutlineThicknessValue = new JLabel("0.015");
        lblOutlineThicknessRowLabel = new JLabel();
        subPen.add(buildSliderMenuPanel(lblOutlineThicknessRowLabel,
                "obj3DViewer.menu.render.pen.outlineThickness", outlineThicknessSlider, lblOutlineThicknessValue));
        menuRenderizacao.add(subPen);

        return menuRenderizacao;
    }

    /**
     * NOVO: assinatura muda para receber o JLabel a ser preenchido e a CHAVE i18n
     * (em vez do texto já traduzido), para permitir retradução depois.
     */
    private JPanel buildSliderMenuPanel(JLabel labelRef, String i18nKey, JSlider slider, JLabel valueLabel) {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setBorder(BorderFactory.createEmptyBorder(4, 10, 4, 10));

        labelRef.setText(I18N.get(i18nKey));
        labelRef.setFont(UIConfig.FONT_SMALL);
        valueLabel.setFont(UIConfig.FONT_SMALL);
        valueLabel.setPreferredSize(new Dimension(45, 20));

        slider.setPreferredSize(new Dimension(160, slider.getPreferredSize().height));

        row.add(labelRef, BorderLayout.WEST);
        row.add(slider, BorderLayout.CENTER);
        row.add(valueLabel, BorderLayout.EAST);
        return row;
    }

    // ──────────────────────────────────────────────────────────
    // Listeners
    // ──────────────────────────────────────────────────────────
    private void setupListeners() {
        keyLightSlider.addChangeListener(e -> {
            float value = keyLightSlider.getValue() / 100.0f;
            lblKeyLightValue.setText(String.format("%.2f", value));
            app.setKeyLightIntensity(value);
        });

        fillLightSlider.addChangeListener(e -> {
            float value = fillLightSlider.getValue() / 100.0f;
            lblFillLightValue.setText(String.format("%.2f", value));
            app.setFillLightIntensity(value);
        });

        creaseAngleSlider.addChangeListener(e -> {
            int degrees = creaseAngleSlider.getValue();
            lblCreaseAngleValue.setText(degrees + "°");
            app.setCreaseAngle(degrees);
        });

        outlineThicknessSlider.addChangeListener(e -> {
            float ratio = outlineThicknessSlider.getValue() / 1000.0f;
            lblOutlineThicknessValue.setText(String.format("%.3f", ratio));
            app.setOutlineThickness(ratio);
        });

        btnToolOrbit.addActionListener(e -> selectTool(Obj3DApp.ToolMode.ORBIT, Cursor.getDefaultCursor()));
        btnToolZoom.addActionListener(e -> selectTool(Obj3DApp.ToolMode.ZOOM, createZoomCursor()));
        btnToolPan.addActionListener(e -> selectTool(Obj3DApp.ToolMode.PAN, Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)));
    }

    private void chooseBackgroundColor() {
        Color chosen = JColorChooser.showDialog(this, I18N.get("obj3DViewer.dialog.chooseBgColor.title"), Color.DARK_GRAY);
        if (chosen != null) {
            ColorRGBA rgba = new ColorRGBA(
                    chosen.getRed() / 255f, chosen.getGreen() / 255f,
                    chosen.getBlue() / 255f, 1f);
            app.setBackgroundColor(rgba);
        }
    }

    private void locateTextures() {
        JFileChooser chooser = new JFileChooser();
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setCurrentDirectory(currentObjFile);
        chooser.setApproveButtonText(I18N.get("obj3DViewer.dialog.locateTextures.approve"));
        chooser.setDialogTitle(I18N.get("obj3DViewer.dialog.locateTextures.title"));

        if (chooser.showOpenDialog(this) == JFileChooser.APPROVE_OPTION) {
            File folder = chooser.getSelectedFile();

            modelInfoState = ModelInfoState.RELOADING_TEXTURES;
            lastTextureFolderName = folder.getName();
            rebuildModelInfo();

            app.addTextureSearchPathAndReload(folder,
                    () -> SwingUtilities.invokeLater(() -> {
                        lastTriangleCount = app.countTriangles();
                        modelInfoState = ModelInfoState.LOADED;
                        rebuildModelInfo();

                        JOptionPane.showMessageDialog(this,
                                I18N.get("obj3DViewer.dialog.texturesReloaded.message"),
                                I18N.get("obj3DViewer.dialog.texturesReloaded.title"),
                                JOptionPane.INFORMATION_MESSAGE);
                    }),
                    (errorMsg) -> SwingUtilities.invokeLater(() -> {
                        modelInfoState = ModelInfoState.RELOAD_ERROR;
                        rebuildModelInfo();

                        JOptionPane.showMessageDialog(this,
                                I18N.get("obj3DViewer.dialog.reloadFailed.message") + "\n" + errorMsg,
                                I18N.get("obj3DViewer.dialog.error.title"),
                                JOptionPane.ERROR_MESSAGE);
                    })
            );
        }
    }

    private void showScreenshotDialog() {
        JCheckBox chkTransparent = new JCheckBox(I18N.get("obj3DViewer.dialog.screenshot.transparentBg"), false);
        JCheckBox chkShowGridOpt = new JCheckBox(I18N.get("obj3DViewer.dialog.screenshot.showGrid"), chkGrid.isSelected());

        JPanel resolutionRow = new JPanel(new BorderLayout(8, 0));
        resolutionRow.add(new JLabel(I18N.get("obj3DViewer.dialog.screenshot.resolution")), BorderLayout.WEST);
        refreshResolutionCombo(); // popula/traduz os itens antes de exibir
        resolutionCombo.setSelectedIndex(0);
        resolutionRow.add(resolutionCombo, BorderLayout.CENTER);

        JPanel optionsPanel = new JPanel();
        optionsPanel.setLayout(new BoxLayout(optionsPanel, BoxLayout.Y_AXIS));
        optionsPanel.add(resolutionRow);
        optionsPanel.add(Box.createVerticalStrut(8));
        optionsPanel.add(chkTransparent);
        optionsPanel.add(chkShowGridOpt);

        int result = JOptionPane.showConfirmDialog(this, optionsPanel,
                I18N.get("obj3DViewer.dialog.screenshot.title"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);

        if (result != JOptionPane.OK_OPTION) return;

        JFileChooser saveChooser = new JFileChooser();
        saveChooser.setDialogTitle(I18N.get("obj3DViewer.dialog.savePng.title"));
        saveChooser.setFileFilter(new javax.swing.filechooser.FileNameExtensionFilter(
                I18N.get("obj3DViewer.dialog.savePng.filterDescription"), "png"));
        saveChooser.setSelectedFile(new File(currentObjFile.getName().replaceAll("\\.obj$", "")
                + I18N.get("obj3DViewer.dialog.savePng.suffix") + ".png"));

        if (saveChooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return;

        File outputFile = saveChooser.getSelectedFile();
        if (!outputFile.getName().toLowerCase().endsWith(".png")) {
            outputFile = new File(outputFile.getParentFile(), outputFile.getName() + ".png");
        }

        int selectedIndex = resolutionCombo.getSelectedIndex();
        int[] resolution = RESOLUTION_VALUES[selectedIndex];
        Integer captureWidth = (resolution != null) ? resolution[0] : null;
        Integer captureHeight = (resolution != null) ? resolution[1] : null;

        File finalOutputFile = outputFile;
        screenshotManager.captureScreenshot(outputFile, chkTransparent.isSelected(), chkShowGridOpt.isSelected(),
                captureWidth, captureHeight,
                () -> SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this,
                                I18N.get("obj3DViewer.dialog.screenshotSaved.message") + "\n" + finalOutputFile.getAbsolutePath(),
                                I18N.get("obj3DViewer.dialog.success.title"), JOptionPane.INFORMATION_MESSAGE)),
                (errorMsg) -> SwingUtilities.invokeLater(() ->
                        JOptionPane.showMessageDialog(this,
                                I18N.get("obj3DViewer.dialog.screenshotFailed.message") + "\n" + errorMsg,
                                I18N.get("obj3DViewer.dialog.error.title"), JOptionPane.ERROR_MESSAGE))
        );
    }

    /** NOVO: (re)popula o combo de resolução com o item traduzido no índice 0. */
    private void refreshResolutionCombo() {
        int selectedIndex = resolutionCombo.getSelectedIndex();
        resolutionCombo.removeAllItems();
        resolutionCombo.addItem(I18N.get("obj3DViewer.dialog.screenshot.resolution.viewport"));
        for (int i = 1; i < RESOLUTION_FIXED_LABELS.length; i++) {
            resolutionCombo.addItem(RESOLUTION_FIXED_LABELS[i]);
        }
        if (selectedIndex >= 0) resolutionCombo.setSelectedIndex(selectedIndex);
    }

    private void selectTool(Obj3DApp.ToolMode mode, Cursor cursor) {
        app.setToolMode(mode);
        jmeCanvas.setCursor(cursor);
    }

    private Cursor createZoomCursor() {
        int size = 32;
        BufferedImage cursorImg = new BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g2 = cursorImg.createGraphics();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        g2.setColor(Color.BLACK);
        g2.setStroke(new BasicStroke(2f));
        g2.drawOval(4, 4, 14, 14);
        g2.drawLine(16, 16, 24, 24);
        g2.drawLine(8, 11, 14, 11);
        g2.drawLine(11, 8, 11, 14);
        g2.dispose();
        return Toolkit.getDefaultToolkit().createCustomCursor(cursorImg, new Point(11, 11), "zoomCursor");
    }

    private void loadModel(File objFile) {
        currentObjFile = objFile;
        titleState = TitleState.LOADING;
        rebuildTitle();

        modelInfoState = ModelInfoState.LOADING;
        rebuildModelInfo();

        app.loadObjFile(objFile,
                () -> SwingUtilities.invokeLater(() -> {
                    titleState = TitleState.LOADED;
                    rebuildTitle();

                    lastTriangleCount = app.countTriangles();
                    lastFileSizeMB = (double) objFile.length() / (1024 * 1024);
                    modelInfoState = ModelInfoState.LOADED;
                    rebuildModelInfo();

                    groupVisibilityPanel.refresh();
                    materialsPanel.refresh();
                }),
                (errorMsg) -> SwingUtilities.invokeLater(() -> {
                    titleState = TitleState.ERROR;
                    rebuildTitle();

                    modelInfoState = ModelInfoState.ERROR;
                    rebuildModelInfo();

                    JOptionPane.showMessageDialog(this,
                            I18N.get("obj3DViewer.dialog.loadFailed.message") + "\n\n"
                                    + I18N.get("obj3DViewer.dialog.loadFailed.detail") + "\n" + errorMsg,
                            I18N.get("obj3DViewer.dialog.error.title"), JOptionPane.ERROR_MESSAGE);
                })
        );
    }

    // ── NOVO: reconstrução de textos dependentes de estado ──────────

    private void rebuildTitle() {
        String fileName = currentObjFile != null ? currentObjFile.getName() : "";
        String title = switch (titleState) {
            case LOADING -> I18N.get("obj3DViewer.title.loading").replace("{0}", fileName);
            case LOADED  -> I18N.get("obj3DViewer.title.loaded").replace("{0}", fileName);
            case ERROR   -> I18N.get("obj3DViewer.title.error").replace("{0}", fileName);
        };
        setTitle(title);
    }

    private void rebuildModelInfo() {
        String text = switch (modelInfoState) {
            case NONE -> "";
            case LOADING -> I18N.get("obj3DViewer.modelInfo.loading");
            case LOADED -> I18N.get("obj3DViewer.modelInfo.loaded")
                    .replace("{0}", String.valueOf(lastTriangleCount))
                    .replace("{1}", String.format("%.2f", lastFileSizeMB));
            case ERROR -> I18N.get("obj3DViewer.modelInfo.error");
            case RELOADING_TEXTURES -> I18N.get("obj3DViewer.modelInfo.reloadingTextures")
                    .replace("{0}", lastTextureFolderName != null ? lastTextureFolderName : "");
            case RELOAD_ERROR -> I18N.get("obj3DViewer.modelInfo.reloadError");
        };
        lblModelInfo.setText(text);
    }

    // ── i18n ─────────────────────────────────────────────────────
    private void updateTexts() {
        // Toolbar
        btnToolOrbit.setText(I18N.get("obj3DViewer.tool.orbit"));
        btnToolZoom.setText(I18N.get("obj3DViewer.tool.zoom"));
        btnToolPan.setText(I18N.get("obj3DViewer.tool.pan"));
        btnQuickReset.setText(I18N.get("obj3DViewer.resetCamera"));

        // Status bar
        lblHint.setText(I18N.get("obj3DViewer.hint"));
        rebuildModelInfo();
        rebuildTitle();

        // Menus
        menuArquivo.setText(I18N.get("obj3DViewer.menu.file"));
        itemLocateTextures.setText(I18N.get("obj3DViewer.menu.file.locateTextures"));
        itemScreenshot.setText(I18N.get("obj3DViewer.menu.file.screenshot"));

        menuCamera.setText(I18N.get("obj3DViewer.menu.camera"));
        itemResetCamera.setText(I18N.get("obj3DViewer.resetCamera"));
        for (int i = 0; i < VIEW_KEYS.length; i++) {
            cameraViewItems[i].setText(I18N.get(VIEW_KEYS[i]));
        }

        menuIluminacao.setText(I18N.get("obj3DViewer.menu.lighting"));
        itemResetLight.setText(I18N.get("obj3DViewer.menu.lighting.resetLight"));
        chkShowLightGizmo.setText(I18N.get("obj3DViewer.menu.lighting.showGizmo"));
        chkFillLight.setText(I18N.get("obj3DViewer.menu.lighting.fillLight"));
        lblKeyLightRowLabel.setText(I18N.get("obj3DViewer.menu.lighting.keyLight"));
        lblFillLightRowLabel.setText(I18N.get("obj3DViewer.menu.lighting.fillLightSlider"));

        menuRenderizacao.setText(I18N.get("obj3DViewer.menu.render"));
        subEstilo.setText(I18N.get("obj3DViewer.menu.render.style"));
        for (int i = 0; i < STYLE_KEYS.length; i++) {
            styleItems[i].setText(I18N.get(STYLE_KEYS[i]));
        }
        chkWireframe.setText(I18N.get("obj3DViewer.menu.render.wireframe"));
        chkGrid.setText(I18N.get("obj3DViewer.menu.render.grid"));
        itemBgColor.setText(I18N.get("obj3DViewer.menu.render.bgColor"));
        subPen.setText(I18N.get("obj3DViewer.menu.render.pen"));
        lblCreaseAngleRowLabel.setText(I18N.get("obj3DViewer.menu.render.pen.creaseAngle"));
        lblOutlineThicknessRowLabel.setText(I18N.get("obj3DViewer.menu.render.pen.outlineThickness"));
    }

    @Override
    public void onLanguageChanged(Locale newLocale) {
        updateTexts();
        revalidate();
        repaint();
    }
}