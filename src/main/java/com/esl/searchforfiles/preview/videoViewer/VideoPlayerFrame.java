package com.esl.searchforfiles.preview.videoViewer;


import com.esl.searchforfiles.Video.FFmpegBridge;
import com.esl.searchforfiles.configuration.UIConfig;
import com.esl.searchforfiles.localization.I18N;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.List;
import java.util.Locale;

public class VideoPlayerFrame extends JFrame implements I18N.LanguageChangeListener{

    final javax.swing.Timer clickTimer = new javax.swing.Timer(250, null);
    private final VideoPreviewPanel playerPanel;
    private final JSlider timeSlider;
    private final JSlider volumeSlider;
    private final JButton btnPlayPause;
    private final JButton btnRewind;
    private final JButton btnFastForward;
    private final JButton btnStop;
    private final JButton btnCapture;
    private final JToggleButton btnMute;
    private final JLabel lblTime;
    private final JComboBox<String> audioTrackCombo = new JComboBox<>();
    private final JComboBox<String> subtitleTrackCombo = new JComboBox<>();
    private boolean suppressComboEvents = false;
    private final File currentVideoFile;
    private final JPanel controlPanel;
    private int prevW = 800, prevH = 600, prevX = 0, prevY = 0;
    private boolean isFullscreen = false;
    private boolean videoHasFinished = false;
    private boolean sliderIsChanging = false;
    private double videoDuration = 120.0; // Fallback padrao
    private long   currentFrameNumber = 0;


    public VideoPlayerFrame(Window owner, File videoFile) {
        this.currentVideoFile = videoFile;
        setTitle(I18N.get("videoPlayerFrame.title") + videoFile.getName());
        setDefaultCloseOperation(JFrame.DISPOSE_ON_CLOSE);
        setLayout(new BorderLayout());
        setIconImages(UIConfig.IconsConfig(this));

        if (owner != null) owner.setEnabled(false);

        playerPanel = new VideoPreviewPanel();
        add(playerPanel, BorderLayout.CENTER);

        // Barra Inferior de Controles
        controlPanel = new JPanel();
        controlPanel.setLayout(new BoxLayout(controlPanel, BoxLayout.Y_AXIS));
        controlPanel.setBorder(BorderFactory.createEmptyBorder(8, 8, 8, 8));

        // Painel do Slider de Linha de Tempo
        JPanel timePanel = new JPanel(new BorderLayout(5, 0));
        timeSlider = new JSlider(0, 1000, 0);
        lblTime = new JLabel("00:00 / 00:00");
        timePanel.add(timeSlider, BorderLayout.CENTER);
        timePanel.add(lblTime, BorderLayout.EAST);

        // Painel dos Botões operacionais
        JPanel buttonPanel = new JPanel(new BorderLayout());
        JPanel leftButtonsPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        btnPlayPause  = UIConfig.makeHighlightedMediumBtn("Pause", "",135,35);
        btnRewind = new JButton("<");
        btnFastForward = new JButton(">");
        btnStop = new JButton("Stop");
        btnMute = new JToggleButton("Mute");
        btnCapture = new JButton("Capture");


        volumeSlider = new JSlider(0, 100, 80);
        volumeSlider.setPreferredSize(new Dimension(120, 20));
        JLabel lblVolume = new JLabel("Vol:");


        JLabel lblVideoInfo = new JLabel("");
        lblVideoInfo.setForeground(Color.GRAY); // Cor cinza discreta para os metadados
        lblVideoInfo.setFont(UIConfig.FONT_SMALL);

        btnPlayPause.setFont(UIConfig.FONT_DEFAULT);
        btnRewind.setFont(UIConfig.FONT_DEFAULT);
        btnFastForward.setFont(UIConfig.FONT_DEFAULT);
        btnStop.setFont(UIConfig.FONT_DEFAULT);
        btnMute.setFont(UIConfig.FONT_DEFAULT);
        lblVolume.setFont(UIConfig.FONT_DEFAULT);
        lblTime.setFont(UIConfig.FONT_DEFAULT);
        audioTrackCombo.setFont(UIConfig.FONT_DEFAULT);

        subtitleTrackCombo.setFont(UIConfig.FONT_DEFAULT);

        JLabel lblAudioTrack = new JLabel("Audio:");
        lblAudioTrack.setFont(UIConfig.FONT_DEFAULT);

        JLabel lblSubtitleTrack = new JLabel(I18N.get("videoPlayerFrame.subtitleTrackCombo.addItem"));
        lblSubtitleTrack.setFont(UIConfig.FONT_DEFAULT);


        leftButtonsPanel.add(btnPlayPause);
        leftButtonsPanel.add(btnRewind);
        leftButtonsPanel.add(btnFastForward);
        leftButtonsPanel.add(btnStop);
        leftButtonsPanel.add(btnMute);
        leftButtonsPanel.add(lblVolume);
        leftButtonsPanel.add(volumeSlider);
        leftButtonsPanel.add(lblAudioTrack);
        leftButtonsPanel.add(audioTrackCombo);
        leftButtonsPanel.add(lblSubtitleTrack);
        leftButtonsPanel.add(subtitleTrackCombo);
        leftButtonsPanel.add(btnCapture);

        JPanel rightInfoPanel = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 2));
        rightInfoPanel.add(lblVideoInfo);

        buttonPanel.add(leftButtonsPanel, BorderLayout.WEST);
        buttonPanel.add(rightInfoPanel, BorderLayout.EAST);

        controlPanel.add(timePanel);
        controlPanel.add(Box.createVerticalStrut(5));
        controlPanel.add(buttonPanel);
        add(controlPanel, BorderLayout.SOUTH);

        // Lógicas e Listeners de Interação
        setupListeners();

        // Configura o atalho de teclado para a Barra de Espaço
        setupKeyboardShortcuts();

        if (playerPanel.open(videoFile.getAbsolutePath())) {
            FFmpegBridge tempBridge = new FFmpegBridge();
            long nativeCtx = tempBridge.openVideo(videoFile.getAbsolutePath());

            // ── CONFIGURAÇÃO DE FALLBACK PARA ÁUDIO PURO ──
            // Se o arquivo não tiver vídeo, assumimos um tamanho padrão elegante de player de música
            int nativeW = tempBridge.getWidth(nativeCtx);

            int nativeH = tempBridge.getHeight(nativeCtx);

            boolean isPureAudio = (nativeW <= 0 || nativeH <= 0);
            if (isPureAudio) {
                nativeW = 860; // Largura mínima padrão que já configuramos para a janela
                nativeH = 250; // Altura compacta ideal para players de áudio
            }

            double fps = 0.0;
            String codecName = I18N.get("videoPlayerFrame.UnknowString");
            String containerFormat = I18N.get("videoPlayerFrame.UnknowString");

            if (nativeCtx != 0L) {
                fps = tempBridge.getFrameRate(nativeCtx);
                codecName = tempBridge.getVideoCodecName(nativeCtx).toUpperCase();
                containerFormat = tempBridge.getContainerFormatName(nativeCtx).toUpperCase();

                // Simplifica nomes de formatos do FFmpeg
                if (containerFormat.contains("MATROSKA")) containerFormat = "MKV";
                if (containerFormat.contains("MOV,MP4")) containerFormat = "MP4";
                if (containerFormat.contains("FLAC")) containerFormat = "FLAC";
                if (containerFormat.contains("OGG")) containerFormat = "OGG";
                if (containerFormat.contains("WAV")) containerFormat = "WAV";

                if (containerFormat.contains("MP3") && nativeW < 860) {
                    nativeW = 860;
                }

                long totalFrames = tempBridge.getTotalFrames(nativeCtx);
                double duration = tempBridge.getDurationInSeconds(nativeCtx);

                if (duration > 0) {
                    videoDuration = duration;
                } else if (totalFrames > 0 && fps > 0) {
                    videoDuration = (double) totalFrames / fps;
                }
                tempBridge.closeVideo(nativeCtx);
            }

            double fileSizeInMB = (double) videoFile.length() / (1024 * 1024);

            // Se for áudio puro, removemos a informação de resolução (0x0) e FPS do texto
            if (isPureAudio) {
                lblVideoInfo.setText(String.format("ÁUDIO | Codec: %s | Format: %s | %.1f MB",
                        codecName, containerFormat, fileSizeInMB));
            } else {
                lblVideoInfo.setText(String.format("%d×%d | %.0f FPS | Codec: %s | Format: %s | %.1f MB",
                        nativeW, nativeH, fps, codecName, containerFormat, fileSizeInMB));
            }

            updateTimeLabel(0.0);
            playerPanel.setVolume(0.8f);

            // Configura as dimensões preferidas e mínimas
            playerPanel.setPreferredSize(new Dimension(nativeW, nativeH));
            pack();

            setMinimumSize(new Dimension(680, 350)); // Garante espaço para a barra de botões

            Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
            int idealW = Math.max(680, Math.min(nativeW, (int) (screenSize.width * 0.8)));
            int idealH = Math.max(350, Math.min(nativeH + 80, (int) (screenSize.height * 0.8)));
            setSize(idealW, idealH);

            if(playerPanel.isAudio()) {
                btnCapture.setVisible(false);
                audioTrackCombo.setVisible(false);
                subtitleTrackCombo.setVisible(false);
                lblAudioTrack.setVisible(false);
                lblSubtitleTrack.setVisible(false);
            }

            setLocationRelativeTo(null);
            playerPanel.play();
            populateTrackCombos();
        } else {
            // Caso falhe ao abrir, define um tamanho padrão e exibe aviso
            setSize(800, 600);
            setLocationRelativeTo(null);
            btnPlayPause.setText("Play");
        }
        setVisible(true);

        // Listener de fechamento para liberar ponteiros de memória C
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                playerPanel.stop();
                if (owner != null) {
                    owner.setEnabled(true);
                    owner.toFront();
                }
            }
        });

        I18N.addLanguageChangeListener(this);
    }

    private void setupListeners() {
        btnPlayPause.addActionListener(e -> togglePlayPause());

        btnRewind.addActionListener(e -> stepSeconds(-5.0));
        btnFastForward.addActionListener(e -> stepSeconds(5.0));

        btnStop.addActionListener(e -> {
            playerPanel.stop();
            btnPlayPause.setText("Play");
            timeSlider.setValue(0);
            updateTimeLabel(0.0);
        });

        btnMute.addActionListener(e -> playerPanel.setMute(btnMute.isSelected()));

        volumeSlider.addChangeListener(e -> {
            float volValue = volumeSlider.getValue() / 100.0f;
            playerPanel.setVolume(volValue);
        });
        clickTimer.setRepeats(false); // Garante que o timer execute apenas uma vez por


        timeSlider.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                sliderIsChanging = true;
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                double ratio         = timeSlider.getValue() / 1000.0;
                double targetSeconds = ratio * videoDuration;

                // Atualiza label imediatamente para feedback visual
                updateTimeLabel(targetSeconds);

                // Seek + exibe o frame mesmo pausado
                new Thread(() -> playerPanel.seekAndRefresh(targetSeconds),
                        "SeekThread").start();

                sliderIsChanging = false;
            }
        });

        playerPanel.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                if (e.getClickCount() == 1) {
                    // Configura a ação que será executada se for APENAS um clique simples
                    clickTimer.addActionListener(new java.awt.event.ActionListener() {
                        @Override
                        public void actionPerformed(java.awt.event.ActionEvent ae) {
                            togglePlayPause();
                            // Remove o listener para não acumular ações em cliques futuros
                            clickTimer.removeActionListener(this);
                        }
                    });
                    clickTimer.start(); // Inicia a contagem regressiva de 250ms
                } else if (e.getClickCount() == 2) {
                    // Se for um clique duplo, cancela o temporizador imediatamente
                    // impedindo que o vídeo pause/toque por acidente
                    if (clickTimer.isRunning()) {
                        clickTimer.stop();
                        // Limpa quaisquer listeners pendentes acumulados na fila do temporizador
                        for (java.awt.event.ActionListener al : clickTimer.getActionListeners()) {
                            clickTimer.removeActionListener(al);
                        }
                    }
                    toggleWindowMode(); // Executa a alternância de tela cheia
                }
            }
        });


        // Feedback contínuo da thread de reprodução nativa para atualizar os elementos visuais
        playerPanel.setTimeUpdateCallback(currentSeconds -> {
            if (!sliderIsChanging) {
                currentFrameNumber = (long)(currentSeconds * playerPanel.getFrameRate());
                int sliderValue = (int) ((currentSeconds / videoDuration) * 1000.0);
                timeSlider.setValue(sliderValue);
                updateTimeLabel(currentSeconds);
            }
        });

        playerPanel.setOnPlaybackFinished(() -> {
            btnPlayPause.setText("Play");
            timeSlider.setValue(0);
            updateTimeLabel(0.0);
            videoHasFinished = true; // MARCA QUE O VÍDEO CHEGOU AO FIM
        });

        audioTrackCombo.addActionListener(e -> {
            if (suppressComboEvents) return;
            int idx = audioTrackCombo.getSelectedIndex();
            if (idx >= 0) playerPanel.setAudioTrack(idx);
        });

        subtitleTrackCombo.addActionListener(e -> {
            if (suppressComboEvents) return;
            int idx = subtitleTrackCombo.getSelectedIndex() - 1;
            System.out.println("[UI] Selecionando legenda idx=" + idx);
            playerPanel.setSubtitleTrack(idx);
        });

        btnCapture.addActionListener(e -> {
           playerPanel.captureFrame(currentVideoFile.getAbsolutePath(),currentFrameNumber);
        });

    }

    private void populateTrackCombos() {
        suppressComboEvents = true;

        audioTrackCombo.removeAllItems();
        List<String> audioTracks = playerPanel.getAudioTracks();
        for (int i = 0; i < audioTracks.size(); i++) {
            audioTrackCombo.addItem("Áudio " + (i + 1) + " (" + audioTracks.get(i) + ")");
        }
        audioTrackCombo.setEnabled(audioTracks.size() > 1);
        if (audioTracks.size() > 0) audioTrackCombo.setSelectedIndex(0);

        subtitleTrackCombo.removeAllItems();
        subtitleTrackCombo.addItem(I18N.get("videoPlayerFrame.subtitleTrackCombo.addItem1"));
        List<String> subTracks = playerPanel.getSubtitleTracks();
        for (int i = 0; i < subTracks.size(); i++) {
            subtitleTrackCombo.addItem(I18N.get("videoPlayerFrame.subtitleTrackCombo.addItem") + (i + 1) + " (" + subTracks.get(i) + ")");
        }
        subtitleTrackCombo.setEnabled(subTracks.size() > 0);
        subtitleTrackCombo.setSelectedIndex(0);

        suppressComboEvents = false;
    }

    private void togglePlayPause() {
        if (btnPlayPause.getText().equals("Play")) {
            // CORREÇÃO: Se o contexto foi fechado pelo Stop OU se o vídeo chegou ao fim (EOF)
            if (playerPanel.getVideoCtx() == 0L || videoHasFinished) {

                // Garante que o painel feche qualquer rastro do vídeo anterior antes de reabrir
                playerPanel.stop();

                // Reabre o arquivo do início
                if (playerPanel.open(currentVideoFile.getAbsolutePath())) {
                    playerPanel.setVolume(volumeSlider.getValue() / 100.0f);
                    videoHasFinished = false; // Reseta a flag, pois o vídeo começou de novo
                }
            }

            playerPanel.play();
            populateTrackCombos();
            btnPlayPause.setText("Pause");
        } else {
            playerPanel.pause();
            btnPlayPause.setText("Play");
        }
    }


    private void setupKeyboardShortcuts() {
        JComponent rootComponent = getRootPane();
        InputMap inputMap = rootComponent.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
        ActionMap actionMap = rootComponent.getActionMap();

        // [Atalho Existente] Barra de Espaço
        inputMap.put(KeyStroke.getKeyStroke("SPACE"), "togglePlayPauseAction");
        actionMap.put("togglePlayPauseAction", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                togglePlayPause();
            }
        });

        // [Atalho Existente] Tecla ESC
        inputMap.put(KeyStroke.getKeyStroke("ESCAPE"), "exitFullscreenAction");
        actionMap.put("exitFullscreenAction", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (isFullscreen) exitFullscreen();
            }
        });

        // ── NOVO ATALHO: Seta para a ESQUERDA (Retrocede 5s) ──
        inputMap.put(KeyStroke.getKeyStroke("LEFT"), "rewindAction");
        actionMap.put("rewindAction", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stepSeconds(-5.0);
            }
        });

        // ── NOVO ATALHO: Seta para a DIREITA (Avança 5s) ──
        inputMap.put(KeyStroke.getKeyStroke("RIGHT"), "fastForwardAction");
        actionMap.put("fastForwardAction", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                stepSeconds(5.0);
            }
        });
    }

    private void updateTimeLabel(double currentSeconds) {
        lblTime.setText(formatTime(currentSeconds) + " / " + formatTime(videoDuration));
    }

    private String formatTime(double seconds) {
        int totalSec = (int) seconds;
        int mins = totalSec / 60;
        int secs = totalSec % 60;
        return String.format("%02d:%02d", mins, secs);
    }


    private void toggleWindowMode() {
        if (!isFullscreen) {
            // Salva a posição e o tamanho atual da janela para poder voltar depois
            prevW = getWidth();
            prevH = getHeight();
            prevX = getX();
            prevY = getY();

            dispose(); // Desmanta temporariamente para aplicar propriedades visuais
            setUndecorated(true); // Remove barras de título, bordas e botões do Windows (X, -, [])
            controlPanel.setVisible(false); // Oculta a barra de tempo e botões de controle inferiores

            // Força a janela a ocupar as dimensões exatas de toda a tela atual
            Dimension screenSize = Toolkit.getDefaultToolkit().getScreenSize();
            setBounds(0, 0, screenSize.width, screenSize.height);

            setVisible(true);
            isFullscreen = true;
        } else {
            exitFullscreen();
        }
    }

    /**
     * Centraliza o retorno para o modo janela padrão.
     */
    private void exitFullscreen() {
        if (!isFullscreen) return;

        dispose();
        setUndecorated(false); // Restaura as bordas padrões do sistema operacional
        controlPanel.setVisible(true); // Exibe os controles de vídeo novamente

        // Restaura o tamanho e posição originais que a janela tinha
        setSize(prevW, prevH);
        setLocation(prevX, prevY);

        setVisible(true);
        isFullscreen = false;
    }

    private void stepSeconds(double delta) {
        if (sliderIsChanging) return;

        double currentPos  = playerPanel.getCurrentSeconds();
        double targetPos   = Math.max(0.0, Math.min(videoDuration, currentPos + delta));

        int sliderValue = (int)((targetPos / videoDuration) * 1000.0);
        timeSlider.setValue(sliderValue);
        updateTimeLabel(targetPos);

        // Seek + atualiza frame mesmo pausado
        new Thread(() -> playerPanel.seekAndRefresh(targetPos),
                "SeekThread").start();
    }

    @Override
    public void onLanguageChanged(Locale newLocale) {
        revalidate();
        repaint();
    }
}