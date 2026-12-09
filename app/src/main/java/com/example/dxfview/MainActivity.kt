<!DOCTYPE html>
<html lang="zh-CN">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0, maximum-scale=1.0, user-scalable=no" />
  <title>裁片设计与缝份编辑器</title>
  <style>
    :root {
      --bg-canvas: #070c14;
      --bg-panel: #111827;
      --btn-dark: #1f2937;
      --btn-dark-hover: #2b3748;
      --btn-blue: #0ea5e9;
      --btn-purple: #7c3aed;
      --btn-indigo: #6366f1;
      --btn-orange: #ea580c;
      --btn-green: #16a34a;
      --text-main: #f3f4f6;
      --text-muted: #9ca3af;
      --border-subtle: rgba(255, 255, 255, 0.08);
    }

    * {
      box-sizing: border-box;
      user-select: none;
      -webkit-user-select: none;
      -webkit-tap-highlight-color: transparent;
    }

    html, body {
      margin: 0;
      padding: 0;
      width: 100%;
      height: 100%;
      overflow: hidden;
      background-color: var(--bg-canvas);
      color: var(--text-main);
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, "PingFang SC", "Microsoft YaHei", sans-serif;
    }

    #app {
      position: relative;
      width: 100%;
      height: 100%;
    }

    canvas#cadCanvas {
      display: block;
      width: 100%;
      height: 100%;
      touch-action: none;
    }

    /* 顶部栏 */
    .top-bar {
      position: absolute;
      top: 10px;
      left: 10px;
      right: 10px;
      z-index: 20;
      pointer-events: none;
    }

    .top-btn-row {
      display: grid;
      grid-template-columns: repeat(4, 1fr);
      gap: 8px;
      pointer-events: auto;
    }

    .top-btn {
      height: 40px;
      border: none;
      border-radius: 20px;
      color: #fff;
      font-size: 14px;
      font-weight: 600;
      cursor: pointer;
      box-shadow: 0 4px 12px rgba(0, 0, 0, 0.35);
      transition: transform 0.1s ease, opacity 0.15s ease;
    }

    .top-btn:active {
      transform: scale(0.96);
    }

    .btn-open { background-color: var(--btn-indigo); }
    .btn-unit { background-color: #27303f; border: 1px solid rgba(255,255,255,0.12); }
    .btn-center { background-color: var(--btn-purple); }
    .btn-save { background-color: var(--btn-blue); }

    .status-banner {
      margin-top: 8px;
      padding: 4px 8px;
      font-size: 13px;
      color: #e5e7eb;
      text-shadow: 0 1px 4px rgba(0, 0, 0, 0.9);
      pointer-events: none;
      min-height: 22px;
    }

    /* 左侧工具栏 */
    .left-toolbar {
      position: absolute;
      left: 10px;
      top: 50%;
      transform: translateY(-50%);
      z-index: 20;
      display: flex;
      flex-direction: column;
      gap: 8px;
      max-height: calc(100% - 170px);
      overflow-y: auto;
      scrollbar-width: none;
    }
    .left-toolbar::-webkit-scrollbar { display: none; }

    .side-btn {
      min-width: 68px;
      height: 36px;
      padding: 0 10px;
      border-radius: 10px;
      border: 1px solid var(--border-subtle);
      background-color: rgba(25, 34, 48, 0.92);
      color: #e5e7eb;
      font-size: 13px;
      font-weight: 500;
      cursor: pointer;
      display: flex;
      align-items: center;
      justify-content: center;
      transition: background-color 0.12s ease, transform 0.1s ease;
    }

    .side-btn:hover {
      background-color: var(--btn-dark-hover);
    }

    .side-btn:active {
      transform: scale(0.96);
    }

    .side-btn.active {
      background-color: var(--btn-blue);
      color: #ffffff;
      border-color: rgba(255, 255, 255, 0.25);
      font-weight: 600;
    }

    .side-btn.complete-btn {
      background-color: var(--btn-green);
      color: #fff;
      font-weight: 600;
    }

    .side-btn:disabled {
      opacity: 0.4;
      cursor: not-allowed;
    }

    /* 右侧工具栏 */
    .right-toolbar {
      position: absolute;
      right: 10px;
      top: 50%;
      transform: translateY(-50%);
      z-index: 20;
      display: flex;
      flex-direction: column;
      gap: 7px;
      max-height: calc(100% - 170px);
      overflow-y: auto;
      scrollbar-width: none;
    }
    .right-toolbar::-webkit-scrollbar { display: none; }

    /* 底部工具栏 */
    .bottom-toolbar {
      position: absolute;
      bottom: 10px;
      left: 8px;
      right: 8px;
      z-index: 20;
      display: grid;
      grid-template-columns: repeat(6, 1fr);
      gap: 6px;
    }

    .bottom-btn {
      height: 42px;
      border-radius: 12px;
      border: 1px solid var(--border-subtle);
      background-color: var(--btn-dark);
      color: #e5e7eb;
      font-size: 12px;
      font-weight: 600;
      cursor: pointer;
      display: flex;
      flex-direction: column;
      align-items: center;
      justify-content: center;
      line-height: 1.15;
      padding: 2px 4px;
      box-shadow: 0 3px 10px rgba(0, 0, 0, 0.35);
      transition: transform 0.1s ease, opacity 0.15s ease;
    }

    .bottom-btn:active {
      transform: scale(0.96);
    }

    .bottom-btn.fill-on {
      background-color: var(--btn-blue);
      color: #fff;
    }

    .bottom-btn.shadow-on {
      background-color: var(--btn-purple);
      color: #fff;
    }

    .bottom-btn.snap-on {
      background-color: #0d9488;
      color: #fff;
    }

    .bottom-btn.endpoint-on {
      background-color: var(--btn-orange);
      color: #fff;
    }

    .bottom-btn.undo-active {
      background-color: var(--btn-indigo);
      color: #fff;
    }

    .bottom-btn:disabled {
      opacity: 0.45;
      cursor: not-allowed;
    }

    .sub-val {
      font-size: 10px;
      opacity: 0.9;
      font-weight: 500;
    }

    /* 弹窗遮罩与对话框 */
    .modal-backdrop {
      position: fixed;
      inset: 0;
      background: rgba(0, 0, 0, 0.62);
      z-index: 50;
      display: none;
      align-items: center;
      justify-content: center;
      padding: 16px;
    }

    .modal-backdrop.open {
      display: flex;
    }

    .modal-card {
      width: 100%;
      max-width: 340px;
      background: #e9e4f0;
      color: #1f2937;
      border-radius: 22px;
      padding: 20px;
      box-shadow: 0 16px 40px rgba(0, 0, 0, 0.55);
    }

    .modal-title {
      font-size: 18px;
      font-weight: 700;
      margin: 0 0 14px 0;
      color: #111827;
    }

    .opacity-options {
      display: grid;
      grid-template-columns: repeat(3, 1fr);
      gap: 10px;
      margin-bottom: 16px;
    }

    .opacity-choice {
      padding: 12px 6px;
      border-radius: 12px;
      border: 2px solid #cbd5e1;
      background: #ffffff;
      color: #111827;
      font-size: 15px;
      font-weight: 700;
      cursor: pointer;
    }

    .opacity-choice.selected {
      border-color: var(--btn-blue);
      background: #e0f2fe;
      color: #0369a1;
    }

    .input-group {
      margin-bottom: 12px;
    }

    .input-group label {
      display: block;
      font-size: 12px;
      font-weight: 600;
      color: #4b5563;
      margin-bottom: 4px;
    }

    .input-group input {
      width: 100%;
      height: 42px;
      border-radius: 10px;
      border: 2px solid #6d28d9;
      background: #f8fafc;
      color: #111827;
      font-size: 16px;
      font-weight: 600;
      padding: 0 12px;
      outline: none;
    }

    .input-row-2 {
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 10px;
    }

    .modal-actions {
      display: flex;
      justify-content: flex-end;
      gap: 12px;
      margin-top: 14px;
    }

    .modal-btn {
      padding: 8px 16px;
      border-radius: 10px;
      border: none;
      font-size: 14px;
      font-weight: 700;
      cursor: pointer;
      background: transparent;
      color: #5b21b6;
    }

    .modal-btn:hover {
      background: rgba(91, 33, 182, 0.08);
    }
  </style>
</head>
<body>
  <div id="app">
    <canvas id="cadCanvas"></canvas>

    <!-- 顶部栏 -->
    <div class="top-bar">
      <div class="top-btn-row">
        <button id="btnOpen" class="top-btn btn-open">打开</button>
        <button id="btnUnit" class="top-btn btn-unit">单位:cm</button>
        <button id="btnCenter" class="top-btn btn-center">居中</button>
        <button id="btnSavePdf" class="top-btn btn-save">另存</button>
      </div>
      <div id="statusBanner" class="status-banner">单边缝份已与四周对接 2.00 cm（≥1.5cm已自动反折角）</div>
    </div>

    <!-- 左侧主工具栏 -->
    <div id="leftToolbar" class="left-toolbar"></div>

    <!-- 右侧上下文工具栏 -->
    <div id="rightToolbar" class="right-toolbar"></div>

    <!-- 底部工具栏：填色、影子、吸附、端点、撤销、恢复 -->
    <div class="bottom-toolbar">
      <button id="btnFill" class="bottom-btn fill-on">填色开</button>
      <button id="btnShadow" class="bottom-btn shadow-on">影子开</button>
      <button id="btnSnap" class="bottom-btn snap-on">
        <span>吸附开</span>
        <span id="snapSubLabel" class="sub-val">10</span>
      </button>
      <button id="btnEndpoint" class="bottom-btn endpoint-on">端点</button>
      <button id="btnUndo" class="bottom-btn" disabled>撤销</button>
      <button id="btnRedo" class="bottom-btn" disabled>恢复</button>
    </div>

    <!-- 填色透明度弹窗（双击填色按钮触发） -->
    <div id="opacityModal" class="modal-backdrop">
      <div class="modal-card">
        <h3 class="modal-title">填色透明度设置</h3>
        <div class="opacity-options">
          <button type="button" class="opacity-choice" data-opacity="0.2">20%</button>
          <button type="button" class="opacity-choice" data-opacity="0.4">40%</button>
          <button type="button" class="opacity-choice" data-opacity="0.6">60%</button>
        </div>
        <div class="modal-actions">
          <button type="button" id="closeOpacityModal" class="modal-btn">关闭</button>
        </div>
      </div>
    </div>

    <!-- 折线/尺寸输入弹窗 -->
    <div id="dimensionModal" class="modal-backdrop">
      <div class="modal-card">
        <h3 id="dimModalTitle" class="modal-title">折线工具 - 输入尺寸</h3>
        <div class="input-group">
          <label id="dimLengthLabel" for="dimLengthInput">线段长度 (cm)</label>
          <input id="dimLengthInput" type="number" step="any" placeholder="输入数值" />
        </div>
        <div class="input-row-2">
          <div class="input-group">
            <label id="dimDxLabel" for="dimDxInput">ΔX (cm)</label>
            <input id="dimDxInput" type="number" step="any" placeholder="可选" />
          </div>
          <div class="input-group">
            <label id="dimDyLabel" for="dimDyInput">ΔY (cm)</label>
            <input id="dimDyInput" type="number" step="any" placeholder="可选" />
          </div>
        </div>
        <div class="modal-actions">
          <button type="button" id="cancelDimModal" class="modal-btn">取消</button>
          <button type="button" id="confirmDimModal" class="modal-btn">确定</button>
        </div>
      </div>
    </div>

    <!-- 隐藏文件输入（用于打开裁片数据/JSON） -->
    <input id="fileInput" type="file" accept=".json,application/json" style="display:none" />
  </div>

  <script>
    (function () {
      "use strict";

      const PX_PER_CM = 28;
      const SNAP_LEVELS = [5, 10, 20];
      const SNAP_CM_MAP = { 5: 0.5, 10: 1.0, 20: 2.0 };

      const LEFT_TOOLS = [
        { id: "piece", label: "裁片工具" },
        { id: "pointLine", label: "点线工具" },
        { id: "measure", label: "测量" },
        { id: "centerline", label: "中线" },
        { id: "dotWhite", label: "•白" },
        { id: "dashed", label: "虚线" },
        { id: "solid", label: "实线" },
        { id: "wave", label: "波浪线" },
        { id: "arrow", label: "箭头线" }
      ];

      const RIGHT_MENUS = {
        piece: [
          { id: "finish", label: "完成", disabled: true },
          { id: "home", label: "归位" },
          { id: "selectPiece", label: "选裁片" },
          { id: "rotate", label: "旋转" },
          { id: "flip", label: "翻转" },
          { id: "pointShift", label: "点平移" },
          { id: "locate", label: "定位" },
          { id: "rect", label: "矩形" },
          { id: "circle", label: "圆" },
          { id: "polygon", label: "多边形" },
          { id: "seam", label: "缝份", activeByDefault: true },
          { id: "deletePiece", label: "删裁片", disabled: true }
        ],
        pointLine: [
          { id: "finish", label: "完成", isComplete: true },
          { id: "selectLine", label: "选择线" },
          { id: "moveLine", label: "移线" },
          { id: "polyline", label: "折线", activeByDefault: true },
          { id: "circle", label: "圆" },
          { id: "rect", label: "矩形" },
          { id: "polygon", label: "多边形" },
          { id: "divide", label: "等分" },
          { id: "movePoint", label: "移动点" },
          { id: "addPoint", label: "增加点" },
          { id: "deletePoint", label: "删除点" },
          { id: "deleteLine", label: "删线" }
        ],
        measure: [
          { id: "finish", label: "完成", disabled: true },
          { id: "home", label: "归位" },
          { id: "selectPiece", label: "选裁片" },
          { id: "rotate", label: "旋转" },
          { id: "flip", label: "翻转" },
          { id: "pointShift", label: "点平移" },
          { id: "locate", label: "定位" },
          { id: "rect", label: "矩形" },
          { id: "circle", label: "圆" },
          { id: "polygon", label: "多边形" },
          { id: "seam", label: "缝份" },
          { id: "deletePiece", label: "删裁片", disabled: true }
        ]
      };

      function createInitialState() {
        return {
          unit: "cm",
          leftTool: "piece",
          rightAction: {
            piece: "seam",
            pointLine: "polyline",
            measure: "seam"
          },
          fillEnabled: true,
          fillOpacity: 0.4,
          shadowEnabled: true,
          snapEnabled: true,
          snapValue: 10,
          endpointEnabled: true,
          statusText: "单边缝份已与四周对接 2.00 cm（≥1.5cm已自动反折角）",
          pieces: [
            {
              id: "piece-1",
              name: "主裁片",
              color: "#7e22ce",
              points: [
                { x: -64, y: -115 },
                { x: 64, y: -115 },
                { x: 96, y: 220 },
                { x: -96, y: 220 }
              ],
              seamAllowanceCm: 2.0,
              hasSeam: true,
              internalLines: [
                {
                  points: [
                    { x: -52, y: -96 },
                    { x: 52, y: -96 },
                    { x: 78, y: 205 },
                    { x: -78, y: 205 }
                  ],
                  dashed: true,
                  color: "#facc15"
                }
              ]
            }
          ],
          activePieceIndex: 0,
          customLines: [],
          measurePoints: [],
          activePolyline: null,
          view: {
            offsetX: 0,
            offsetY: 20,
            scale: 1
          }
        };
      }

      let state = createInitialState();
      const undoStack = [];
      const redoStack = [];

      function cloneState(s) {
        return JSON.parse(JSON.stringify(s));
      }

      function pushHistory() {
        undoStack.push(cloneState(state));
        if (undoStack.length > 40) undoStack.shift();
        redoStack.length = 0;
        syncUndoRedoButtons();
      }

      function syncUndoRedoButtons() {
        const btnUndo = document.getElementById("btnUndo");
        const btnRedo = document.getElementById("btnRedo");
        btnUndo.disabled = undoStack.length === 0;
        btnRedo.disabled = redoStack.length === 0;
        btnUndo.classList.toggle("undo-active", undoStack.length > 0);
        btnRedo.classList.toggle("undo-active", redoStack.length > 0);
      }

      function pxToCm(px) {
        return px / PX_PER_CM;
      }

      function cmToPx(cm) {
        return cm * PX_PER_CM;
      }

      function parseInputToCm(rawValue) {
        const num = parseFloat(rawValue);
        if (!Number.isFinite(num) || num <= 0) return null;
        return state.unit === "mm" ? num / 10 : num;
      }

      function formatLengthInCurrentUnit(cmVal, decimals = 2) {
        if (state.unit === "mm") {
          return `${(cmVal * 10).toFixed(decimals === 2 ? 1 : decimals)} mm`;
        }
        return `${cmVal.toFixed(decimals)} cm`;
      }

      const canvas = document.getElementById("cadCanvas");
      const ctx = canvas.getContext("2d");

      function resizeCanvas() {
        const dpr = window.devicePixelRatio || 1;
        const rect = canvas.getBoundingClientRect();
        canvas.width = Math.max(1, Math.floor(rect.width * dpr));
        canvas.height = Math.max(1, Math.floor(rect.height * dpr));
        ctx.setTransform(dpr, 0, 0, dpr, 0, 0);
      }

      window.addEventListener("resize", () => {
        resizeCanvas();
        render();
      });

      function getCanvasSize() {
        const rect = canvas.getBoundingClientRect();
        return { width: rect.width, height: rect.height };
      }

      function worldToScreen(pt) {
        const { width, height } = getCanvasSize();
        return {
          x: width / 2 + state.view.offsetX + pt.x * state.view.scale,
          y: height / 2 + state.view.offsetY + pt.y * state.view.scale
        };
      }

      function screenToWorld(sx, sy) {
        const { width, height } = getCanvasSize();
        return {
          x: (sx - width / 2 - state.view.offsetX) / state.view.scale,
          y: (sy - height / 2 - state.view.offsetY) / state.view.scale
        };
      }

      function centerActivePiece() {
        const piece = state.pieces[state.activePieceIndex];
        const { width, height } = getCanvasSize();
        if (!piece || !piece.points || piece.points.length === 0) {
          state.view.offsetX = 0;
          state.view.offsetY = 0;
          state.view.scale = 1;
          return;
        }
        let minX = Infinity, maxX = -Infinity, minY = Infinity, maxY = -Infinity;
        for (const p of piece.points) {
          if (p.x < minX) minX = p.x;
          if (p.x > maxX) maxX = p.x;
          if (p.y < minY) minY = p.y;
          if (p.y > maxY) maxY = p.y;
        }
        const cx = (minX + maxX) / 2;
        const cy = (minY + maxY) / 2;
        const boxW = Math.max(80, maxX - minX);
        const boxH = Math.max(80, maxY - minY);
        const targetW = width * 0.56;
        const targetH = height * 0.52;
        const fitScale = Math.min(1.35, Math.max(0.55, Math.min(targetW / boxW, targetH / boxH)));

        state.view.scale = fitScale;
        state.view.offsetX = -cx * fitScale;
        state.view.offsetY = -cy * fitScale + 12;
      }

      function setStatus(msg) {
        state.statusText = msg;
        document.getElementById("statusBanner").textContent = msg;
      }

      let lastSnapIndicator = null;

      function applySnap(worldPt, excludePoints = []) {
        lastSnapIndicator = null;
        if (!state.snapEnabled) return worldPt;

        const snapCm = SNAP_CM_MAP[state.snapValue] ?? 1.0;
        const snapRadiusPx = cmToPx(snapCm);
        const candidates = [];

        for (const piece of state.pieces) {
          const pts = piece.points || [];
          for (let i = 0; i < pts.length; i++) {
            const a = pts[i];
            const b = pts[(i + 1) % pts.length];
            candidates.push({ x: a.x, y: a.y, kind: "顶点" });
            candidates.push({ x: (a.x + b.x) / 2, y: (a.y + b.y) / 2, kind: "中点" });
          }
        }

        for (const line of state.customLines) {
          for (const p of line.points || []) {
            candidates.push({ x: p.x, y: p.y, kind: "线端点" });
          }
        }

        for (const mp of state.measurePoints) {
          candidates.push({ x: mp.x, y: mp.y, kind: "测量点" });
        }

        const gridStep = cmToPx(0.5);
        const gx = Math.round(worldPt.x / gridStep) * gridStep;
        const gy = Math.round(worldPt.y / gridStep) * gridStep;
        candidates.push({ x: gx, y: worldPt.y, kind: "X对齐" });
        candidates.push({ x: worldPt.x, y: gy, kind: "Y对齐" });

        let bestPt = null;
        let bestDist = Infinity;

        for (const c of candidates) {
          if (excludePoints.some(ep => Math.hypot(ep.x - c.x, ep.y - c.y) < 1)) continue;
          const d = Math.hypot(worldPt.x - c.x, worldPt.y - c.y);
          if (d <= snapRadiusPx && d < bestDist) {
            bestDist = d;
            bestPt = { x: c.x, y: c.y, kind: c.kind };
          }
        }

        if (bestPt) {
          lastSnapIndicator = { x: bestPt.x, y: bestPt.y, value: state.snapValue };
          return { x: bestPt.x, y: bestPt.y };
        }
        return worldPt;
      }

      function computeSeamPolygon(piece) {
        const pts = piece.points;
        if (!pts || pts.length < 3 || !piece.hasSeam) return null;

        const seamPx = cmToPx(piece.seamAllowanceCm || 2.0);
        const foldThresholdPx = cmToPx(1.5);

        const cx = pts.reduce((acc, p) => acc + p.x, 0) / pts.length;
        const cy = pts.reduce((acc, p) => acc + p.y, 0) / pts.length;

        const n = pts.length;
        const outerPoly = [];

        for (let i = 0; i < n; i++) {
          const prev = pts[(i - 1 + n) % n];
          const curr = pts[i];
          const next = pts[(i + 1) % n];

          const v1x = curr.x - prev.x;
          const v1y = curr.y - prev.y;
          const v2x = next.x - curr.x;
          const v2y = next.y - curr.y;

          const len1 = Math.hypot(v1x, v1y) || 1;
          const len2 = Math.hypot(v2x, v2y) || 1;

          let n1x = v1y / len1;
          let n1y = -v1x / len1;
          if ((n1x * (curr.x - cx) + n1y * (curr.y - cy)) < 0) {
            n1x = -n1x;
            n1y = -n1y;
          }

          let n2x = v2y / len2;
          let n2y = -v2x / len2;
          if ((n2x * (curr.x - cx) + n2y * (curr.y - cy)) < 0) {
            n2x = -n2x;
            n2y = -n2y;
          }

          const bisX = n1x + n2x;
          const bisY = n1y + n2y;
          const bisLen = Math.hypot(bisX, bisY) || 1;
          const miterScale = Math.min(2.2, 1 / Math.max(0.45, (n1x * bisX + n1y * bisY) / bisLen));

          outerPoly.push({
            x: curr.x + (bisX / bisLen) * seamPx * miterScale,
            y: curr.y + (bisY / bisLen) * seamPx * miterScale
          });
        }

        const foldLines = [];
        if (seamPx >= foldThresholdPx) {
          const topLeftOuter = outerPoly[0];
          const topRightOuter = outerPoly[1];
          const topLeftBase = pts[0];
          const topRightBase = pts[1];

          const leftFoldTip = {
            x: topLeftBase.x + (topRightBase.x - topLeftBase.x) * 0.34,
            y: topLeftOuter.y + seamPx * 0.22
          };
          foldLines.push([topLeftBase, topLeftOuter, leftFoldTip]);

          const rightFoldTip = {
            x: topRightOuter.x + seamPx * 0.55,
            y: topRightOuter.y + seamPx * 0.12
          };
          foldLines.push([topRightBase, topRightOuter, rightFoldTip]);
        }

        return { outerPoly, foldLines };
      }

      function render() {
        const { width, height } = getCanvasSize();
        ctx.clearRect(0, 0, width, height);

        ctx.fillStyle = "#070c14";
        ctx.fillRect(0, 0, width, height);

        const originScreen = worldToScreen({ x: 0, y: 0 });
        ctx.save();
        ctx.strokeStyle = "rgba(148, 163, 184, 0.14)";
        ctx.lineWidth = 1;
        ctx.beginPath();
        ctx.moveTo(originScreen.x, 0);
        ctx.lineTo(originScreen.x, height);
        ctx.moveTo(0, originScreen.y);
        ctx.lineTo(width, originScreen.y);
        ctx.stroke();
        ctx.restore();

        state.pieces.forEach((piece, idx) => {
          const pts = piece.points;
          if (!pts || pts.length < 3) return;

          if (state.shadowEnabled) {
            ctx.save();
            const shadowOffset = { x: 10, y: 12 };
            ctx.beginPath();
            pts.forEach((p, i) => {
              const sp = worldToScreen({ x: p.x + shadowOffset.x, y: p.y + shadowOffset.y });
              if (i === 0) ctx.moveTo(sp.x, sp.y);
              else ctx.lineTo(sp.x, sp.y);
            });
            ctx.closePath();
            ctx.fillStyle = "rgba(15, 23, 42, 0.55)";
            ctx.fill();
            ctx.restore();
          }

          ctx.save();
          ctx.beginPath();
          pts.forEach((p, i) => {
            const sp = worldToScreen(p);
            if (i === 0) ctx.moveTo(sp.x, sp.y);
            else ctx.lineTo(sp.x, sp.y);
          });
          ctx.closePath();

          if (state.fillEnabled) {
            ctx.globalAlpha = state.fillOpacity;
            ctx.fillStyle = piece.color || "#7e22ce";
            ctx.fill();
            ctx.globalAlpha = 1;
          }

          ctx.strokeStyle = idx === state.activePieceIndex ? "#facc15" : "#38bdf8";
          ctx.lineWidth = 2;
          ctx.stroke();
          ctx.restore();

          for (const il of piece.internalLines || []) {
            if (!il.points || il.points.length < 2) continue;
            ctx.save();
            ctx.strokeStyle = il.color || "#facc15";
            ctx.lineWidth = 1.6;
            ctx.setLineDash(il.dashed ? [6, 4] : []);
            ctx.beginPath();
            il.points.forEach((p, i) => {
              const sp = worldToScreen(p);
              if (i === 0) ctx.moveTo(sp.x, sp.y);
              else ctx.lineTo(sp.x, sp.y);
            });
            if (il.closed !== false) ctx.closePath();
            ctx.stroke();
            ctx.restore();
          }

          const seamData = computeSeamPolygon(piece);
          if (seamData) {
            ctx.save();
            ctx.strokeStyle = "#facc15";
            ctx.lineWidth = 1.6;
            ctx.setLineDash([7, 4]);
            ctx.beginPath();
            seamData.outerPoly.forEach((p, i) => {
              const sp = worldToScreen(p);
              if (i === 0) ctx.moveTo(sp.x, sp.y);
              else ctx.lineTo(sp.x, sp.y);
            });
            ctx.closePath();
            ctx.stroke();

            for (const foldPts of seamData.foldLines) {
              ctx.beginPath();
              foldPts.forEach((p, i) => {
                const sp = worldToScreen(p);
                if (i === 0) ctx.moveTo(sp.x, sp.y);
                else ctx.lineTo(sp.x, sp.y);
              });
              ctx.stroke();
            }
            ctx.restore();
          }

          if (state.endpointEnabled) {
            for (const p of pts) {
              const sp = worldToScreen(p);
              ctx.save();
              ctx.beginPath();
              ctx.arc(sp.x, sp.y, 4.2, 0, Math.PI * 2);
              ctx.fillStyle = "#fb923c";
              ctx.fill();
              ctx.lineWidth = 1.5;
              ctx.strokeStyle = "#fff7ed";
              ctx.stroke();
              ctx.restore();
            }
          }
        });

        for (const line of state.customLines) {
          drawStyledLine(line);
        }

        if (state.activePolyline && state.activePolyline.points.length > 0) {
          drawStyledLine({
            points: state.activePolyline.points,
            style: "solid",
            color: "#38bdf8"
          });
          for (const pt of state.activePolyline.points) {
            const sp = worldToScreen(pt);
            ctx.save();
            ctx.beginPath();
            ctx.arc(sp.x, sp.y, 4.5, 0, Math.PI * 2);
            ctx.fillStyle = "#ffffff";
            ctx.fill();
            ctx.restore();
          }
        }

        if (state.measurePoints.length > 0) {
          for (let i = 0; i < state.measurePoints.length; i++) {
            const mp = state.measurePoints[i];
            const sp = worldToScreen(mp);
            ctx.save();
            ctx.beginPath();
            ctx.arc(sp.x, sp.y, 5, 0, Math.PI * 2);
            ctx.fillStyle = "#22d3ee";
            ctx.fill();
            ctx.restore();

            if (i > 0) {
              const prev = state.measurePoints[i - 1];
              const spPrev = worldToScreen(prev);
              const distCm = pxToCm(Math.hypot(mp.x - prev.x, mp.y - prev.y));

              ctx.save();
              ctx.strokeStyle = "#22d3ee";
              ctx.lineWidth = 2;
              ctx.setLineDash([5, 4]);
              ctx.beginPath();
              ctx.moveTo(spPrev.x, spPrev.y);
              ctx.lineTo(sp.x, sp.y);
              ctx.stroke();
              ctx.setLineDash([]);

              const midX = (spPrev.x + sp.x) / 2;
              const midY = (spPrev.y + sp.y) / 2;
              ctx.font = "600 12px sans-serif";
              ctx.fillStyle = "#67e8f9";
              ctx.fillText(formatLengthInCurrentUnit(distCm), midX + 6, midY - 6);
              ctx.restore();
            }
          }
        }

        if (state.snapEnabled && lastSnapIndicator) {
          const sp = worldToScreen(lastSnapIndicator);
          ctx.save();
          ctx.strokeStyle = "#2dd4bf";
          ctx.lineWidth = 2;
          ctx.beginPath();
          ctx.arc(sp.x, sp.y, 8, 0, Math.PI * 2);
          ctx.stroke();
          ctx.font = "600 11px sans-serif";
          ctx.fillStyle = "#5eead4";
          ctx.fillText(`吸附:${lastSnapIndicator.value}`, sp.x + 11, sp.y - 6);
          ctx.restore();
        }
      }

      function drawStyledLine(line) {
        const pts = line.points;
        if (!pts || pts.length < 2) return;
        ctx.save();
        ctx.strokeStyle = line.color || "#38bdf8";
        ctx.lineWidth = 2;

        if (line.style === "dashed") {
          ctx.setLineDash([6, 4]);
        } else if (line.style === "centerline") {
          ctx.setLineDash([12, 4, 3, 4]);
        } else {
          ctx.setLineDash([]);
        }

        ctx.beginPath();
        pts.forEach((p, idx) => {
          const sp = worldToScreen(p);
          if (idx === 0) ctx.moveTo(sp.x, sp.y);
          else ctx.lineTo(sp.x, sp.y);
        });
        ctx.stroke();

        if (line.style === "arrow" && pts.length >= 2) {
          const pA = worldToScreen(pts[pts.length - 2]);
          const pB = worldToScreen(pts[pts.length - 1]);
          const angle = Math.atan2(pB.y - pA.y, pB.x - pA.x);
          const headLen = 10;
          ctx.setLineDash([]);
          ctx.beginPath();
          ctx.moveTo(pB.x, pB.y);
          ctx.lineTo(pB.x - headLen * Math.cos(angle - Math.PI / 6), pB.y - headLen * Math.sin(angle - Math.PI / 6));
          ctx.moveTo(pB.x, pB.y);
          ctx.lineTo(pB.x - headLen * Math.cos(angle + Math.PI / 6), pB.y - headLen * Math.sin(angle + Math.PI / 6));
          ctx.stroke();
        }

        ctx.restore();
      }

      function renderToolbars() {
        const leftEl = document.getElementById("leftToolbar");
        leftEl.innerHTML = "";
        for (const tool of LEFT_TOOLS) {
          const btn = document.createElement("button");
          btn.className = "side-btn" + (state.leftTool === tool.id ? " active" : "");
          btn.textContent = tool.label;
          btn.addEventListener("click", () => {
            state.leftTool = tool.id;
            if (tool.id === "measure") {
              setStatus("测量工具已激活：点选两点测量距离（支持吸附）");
            } else if (tool.id === "pointLine") {
              setStatus("点线工具已激活：点选连线，或双击输入长度");
            } else if (tool.id === "piece") {
              setStatus("裁片工具已激活");
            }
            renderToolbars();
            render();
          });
          leftEl.appendChild(btn);
        }

        const rightEl = document.getElementById("rightToolbar");
        rightEl.innerHTML = "";
        const menuKey = RIGHT_MENUS[state.leftTool] ? state.leftTool : "piece";
        const items = RIGHT_MENUS[menuKey];
        const currentRightAct = state.rightAction[menuKey];

        for (const item of items) {
          const btn = document.createElement("button");
          const isActive = currentRightAct === item.id;
          btn.className = "side-btn" +
            (item.isComplete ? " complete-btn" : "") +
            (isActive ? " active" : "");
          btn.textContent = item.label;
          btn.disabled = Boolean(item.disabled);

          btn.addEventListener("click", () => {
            handleRightToolClick(menuKey, item);
          });
          rightEl.appendChild(btn);
        }
      }

      function handleRightToolClick(menuKey, item) {
        state.rightAction[menuKey] = item.id;

        if (item.id === "finish" && state.activePolyline && state.activePolyline.points.length >= 2) {
          pushHistory();
          state.customLines.push({
            points: state.activePolyline.points.slice(),
            style: getActiveLineStyle(),
            color: "#38bdf8"
          });
          state.activePolyline = null;
          setStatus("已完成折线绘制");
        } else if (item.id === "home") {
          centerActivePiece();
          setStatus("裁片已归位居中");
        } else if (item.id === "rotate") {
          pushHistory();
          rotatePiece(15);
          setStatus("裁片已顺时针旋转 15°");
        } else if (item.id === "flip") {
          pushHistory();
          flipPieceHorizontal();
          setStatus("裁片已水平翻转");
        } else if (item.id === "seam") {
          pushHistory();
          const piece = state.pieces[state.activePieceIndex];
          if (piece) {
            piece.hasSeam = !piece.hasSeam;
            setStatus(
              piece.hasSeam
                ? `单边缝份已与四周对接 ${piece.seamAllowanceCm.toFixed(2)} ${state.unit}（≥1.5cm已自动反折角）`
                : "缝份已隐藏"
            );
          }
        } else if (item.id === "polyline") {
          openDimensionModal("折线工具 - 输入尺寸");
        } else if (item.id === "deleteLine") {
          if (state.customLines.length > 0) {
            pushHistory();
            state.customLines.pop();
            setStatus("已删除最近一条自定义线");
          }
        }

        renderToolbars();
        syncUndoRedoButtons();
        render();
      }

      function getActiveLineStyle() {
        if (state.leftTool === "dashed") return "dashed";
        if (state.leftTool === "arrow") return "arrow";
        if (state.leftTool === "centerline") return "centerline";
        return "solid";
      }

      function rotatePiece(deg) {
        const piece = state.pieces[state.activePieceIndex];
        if (!piece || !piece.points.length) return;
        const rad = (deg * Math.PI) / 180;
        const cx = piece.points.reduce((s, p) => s + p.x, 0) / piece.points.length;
        const cy = piece.points.reduce((s, p) => s + p.y, 0) / piece.points.length;
        piece.points = piece.points.map(p => {
          const dx = p.x - cx;
          const dy = p.y - cy;
          return {
            x: cx + dx * Math.cos(rad) - dy * Math.sin(rad),
            y: cy + dx * Math.sin(rad) + dy * Math.cos(rad)
          };
        });
      }

      function flipPieceHorizontal() {
        const piece = state.pieces[state.activePieceIndex];
        if (!piece || !piece.points.length) return;
        const cx = piece.points.reduce((s, p) => s + p.x, 0) / piece.points.length;
        piece.points = piece.points.map(p => ({
          x: 2 * cx - p.x,
          y: p.y
        }));
      }

      document.getElementById("btnOpen").addEventListener("click", () => {
        document.getElementById("fileInput").click();
      });

      document.getElementById("fileInput").addEventListener("change", (e) => {
        const file = e.target.files && e.target.files[0];
        if (!file) return;
        const reader = new FileReader();
        reader.onload = () => {
          try {
            const parsed = JSON.parse(String(reader.result));
            if (parsed && Array.isArray(parsed.pieces)) {
              pushHistory();
              state = { ...state, ...parsed };
              centerActivePiece();
              syncAllUI();
              setStatus(`已打开裁片文件：${file.name}`);
            }
          } catch {
            setStatus("文件格式无效，请选择正确的裁片 JSON 文件");
          }
        };
        reader.readAsText(file);
        e.target.value = "";
      });

      document.getElementById("btnUnit").addEventListener("click", () => {
        state.unit = state.unit === "cm" ? "mm" : "cm";
        centerActivePiece();
        syncTopUnitButton();
        setStatus(`单位已切换为 ${state.unit}，裁片已自动居中`);
        render();
      });

      document.getElementById("btnCenter").addEventListener("click", () => {
        centerActivePiece();
        setStatus("裁片已居中显示");
        render();
      });

      document.getElementById("btnSavePdf").addEventListener("click", () => {
        exportCanvasToPdf();
      });

      function exportCanvasToPdf() {
        const { width, height } = getCanvasSize();
        const exportCanvas = document.createElement("canvas");
        exportCanvas.width = Math.max(1, Math.floor(width * 2));
        exportCanvas.height = Math.max(1, Math.floor(height * 2));
        const ectx = exportCanvas.getContext("2d");
        ectx.scale(2, 2);

        ectx.fillStyle = state.fillEnabled ? "#0d1524" : "#ffffff";
        ectx.fillRect(0, 0, width, height);

        for (const piece of state.pieces) {
          const pts = piece.points;
          if (!pts || pts.length < 3) continue;

          ectx.save();
          ectx.beginPath();
          pts.forEach((p, idx) => {
            const sp = worldToScreen(p);
            if (idx === 0) ectx.moveTo(sp.x, sp.y);
            else ectx.lineTo(sp.x, sp.y);
          });
          ectx.closePath();

          if (state.fillEnabled) {
            ectx.globalAlpha = state.fillOpacity;
            ectx.fillStyle = piece.color || "#7e22ce";
            ectx.fill();
            ectx.globalAlpha = 1;
          }

          ectx.strokeStyle = state.fillEnabled ? "#facc15" : "#111827";
          ectx.lineWidth = 2;
          ectx.stroke();
          ectx.restore();

          const seam = computeSeamPolygon(piece);
          if (seam) {
            ectx.save();
            ectx.strokeStyle = state.fillEnabled ? "#facc15" : "#374151";
            ectx.lineWidth = 1.5;
            ectx.setLineDash([6, 4]);
            ectx.beginPath();
            seam.outerPoly.forEach((p, idx) => {
              const sp = worldToScreen(p);
              if (idx === 0) ectx.moveTo(sp.x, sp.y);
              else ectx.lineTo(sp.x, sp.y);
            });
            ectx.closePath();
            ectx.stroke();
            ectx.restore();
          }
        }

        const jpegDataUrl = exportCanvas.toDataURL("image/jpeg", 0.92);
        const base64Jpeg = jpegDataUrl.split(",")[1];
        const binaryString = atob(base64Jpeg);
        const imgLen = binaryString.length;
        const imgBytes = new Uint8Array(imgLen);
        for (let i = 0; i < imgLen; i++) {
          imgBytes[i] = binaryString.charCodeAt(i);
        }

        const pdfW = 595.28;
        const pdfH = Math.round((pdfW * height) / Math.max(1, width));
        const contentStream = `q ${pdfW.toFixed(2)} 0 0 ${pdfH.toFixed(2)} 0 0 cm /Im0 Do Q`;

        const encoder = new TextEncoder();
        const parts = [];
        const offsets = [0];
        let byteCursor = 0;

        function pushChunk(chunk) {
          const arr = typeof chunk === "string" ? encoder.encode(chunk) : chunk;
          parts.push(arr);
          byteCursor += arr.length;
        }

        pushChunk("%PDF-1.4\n");

        function addObj(bodyFn) {
          offsets.push(byteCursor);
          bodyFn();
        }

        addObj(() => {
          pushChunk(`${offsets.length - 1} 0 obj\n<< /Type /Catalog /Pages 2 0 R >>\nendobj\n`);
        });

        addObj(() => {
          pushChunk(`${offsets.length - 1} 0 obj\n<< /Type /Pages /Kids [3 0 R] /Count 1 >>\nendobj\n`);
        });

        addObj(() => {
          pushChunk(`${offsets.length - 1} 0 obj\n<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${pdfW.toFixed(2)} ${pdfH.toFixed(2)}] /Resources << /XObject << /Im0 4 0 R >> >> /Contents 5 0 R >>\nendobj\n`);
        });

        addObj(() => {
          const objId = offsets.length - 1;
          pushChunk(`${objId} 0 obj\n<< /Type /XObject /Subtype /Image /Width ${exportCanvas.width} /Height ${exportCanvas.height} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${imgLen} >>\nstream\n`);
          pushChunk(imgBytes);
          pushChunk(`\nendstream\nendobj\n`);
        });

        addObj(() => {
          const objId = offsets.length - 1;
          const streamBytes = encoder.encode(contentStream);
          pushChunk(`${objId} 0 obj\n<< /Length ${streamBytes.length} >>\nstream\n`);
          pushChunk(streamBytes);
          pushChunk(`\nendstream\nendobj\n`);
        });

        const xrefStart = byteCursor;
        pushChunk(`xref\n0 ${offsets.length}\n`);
        pushChunk("0000000000 65535 f \n");
        for (let i = 1; i < offsets.length; i++) {
          pushChunk(`${String(offsets[i]).padStart(10, "0")} 00000 n \n`);
        }
        pushChunk(`trailer\n<< /Size ${offsets.length} /Root 1 0 R >>\nstartxref\n${xrefStart}\n%%EOF`);

        const blob = new Blob(parts, { type: "application/pdf" });
        const url = URL.createObjectURL(blob);
        const link = document.createElement("a");
        link.href = url;
        link.download = state.fillEnabled
          ? `裁片_填色${Math.round(state.fillOpacity * 100)}%.pdf`
          : "裁片_无填色.pdf";
        document.body.appendChild(link);
        link.click();
        link.remove();
        setTimeout(() => URL.revokeObjectURL(url), 1000);

        setStatus(
          state.fillEnabled
            ? `已另存带颜色 PDF（透明度 ${Math.round(state.fillOpacity * 100)}%）`
            : "已另存无填色 PDF"
        );
      }

      const btnFill = document.getElementById("btnFill");
      let fillClickTimer = null;

      btnFill.addEventListener("click", () => {
        clearTimeout(fillClickTimer);
        fillClickTimer = setTimeout(() => {
          pushHistory();
          state.fillEnabled = !state.fillEnabled;
          syncBottomButtons();
          setStatus(
            state.fillEnabled
              ? `填色已开启（透明度 ${Math.round(state.fillOpacity * 100)}%）`
              : "填色已关闭"
          );
          render();
        }, 220);
      });

      btnFill.addEventListener("dblclick", () => {
        clearTimeout(fillClickTimer);
        openOpacityModal();
      });

      function openOpacityModal() {
        const modal = document.getElementById("opacityModal");
        const choices = modal.querySelectorAll(".opacity-choice");
        choices.forEach(btn => {
          const val = parseFloat(btn.dataset.opacity);
          btn.classList.toggle("selected", Math.abs(val - state.fillOpacity) < 0.01);
        });
        modal.classList.add("open");
      }

      document.querySelectorAll(".opacity-choice").forEach(btn => {
        btn.addEventListener("click", () => {
          const val = parseFloat(btn.dataset.opacity);
          pushHistory();
          state.fillOpacity = val;
          state.fillEnabled = true;
          document.getElementById("opacityModal").classList.remove("open");
          syncBottomButtons();
          setStatus(`填色透明度已设置为 ${Math.round(val * 100)}%`);
          render();
        });
      });

      document.getElementById("closeOpacityModal").addEventListener("click", () => {
        document.getElementById("opacityModal").classList.remove("open");
      });

      document.getElementById("btnShadow").addEventListener("click", () => {
        pushHistory();
        state.shadowEnabled = !state.shadowEnabled;
        syncBottomButtons();
        setStatus(state.shadowEnabled ? "影子已开启" : "影子已关闭");
        render();
      });

      const btnSnap = document.getElementById("btnSnap");
      let snapClickTimer = null;

      btnSnap.addEventListener("click", () => {
        clearTimeout(snapClickTimer);
        snapClickTimer = setTimeout(() => {
          state.snapEnabled = !state.snapEnabled;
          syncBottomButtons();
          setStatus(
            state.snapEnabled
              ? `吸附已开启（当前吸附值 ${state.snapValue}，约 ${SNAP_CM_MAP[state.snapValue]} cm内可吸附）`
              : "吸附已关闭"
          );
          render();
        }, 220);
      });

      btnSnap.addEventListener("dblclick", () => {
        clearTimeout(snapClickTimer);
        const idx = SNAP_LEVELS.indexOf(state.snapValue);
        const nextVal = SNAP_LEVELS[(idx + 1) % SNAP_LEVELS.length];
        state.snapValue = nextVal;
        state.snapEnabled = true;
        syncBottomButtons();
        setStatus(`吸附值已调整为 ${nextVal}（约 ${SNAP_CM_MAP[nextVal]} cm内可吸附，值越大吸附距离越远）`);
        render();
      });

      document.getElementById("btnEndpoint").addEventListener("click", () => {
        state.endpointEnabled = !state.endpointEnabled;
        syncBottomButtons();
        setStatus(state.endpointEnabled ? "端点显示已开启" : "端点显示已关闭");
        render();
      });

      document.getElementById("btnUndo").addEventListener("click", () => {
        if (undoStack.length === 0) return;
        redoStack.push(cloneState(state));
        state = undoStack.pop();
        syncAllUI();
        setStatus("已撤销上一步操作");
        render();
      });

      document.getElementById("btnRedo").addEventListener("click", () => {
        if (redoStack.length === 0) return;
        undoStack.push(cloneState(state));
        state = redoStack.pop();
        syncAllUI();
        setStatus("已恢复操作");
        render();
      });

      function openDimensionModal(titleText = "折线工具 - 输入尺寸") {
        document.getElementById("dimModalTitle").textContent = titleText;
        document.getElementById("dimLengthLabel").textContent = `线段长度 (${state.unit})`;
        document.getElementById("dimDxLabel").textContent = `ΔX (${state.unit})`;
        document.getElementById("dimDyLabel").textContent = `ΔY (${state.unit})`;

        document.getElementById("dimLengthInput").value = "";
        document.getElementById("dimDxInput").value = "";
        document.getElementById("dimDyInput").value = "";
        document.getElementById("dimensionModal").classList.add("open");
        setTimeout(() => document.getElementById("dimLengthInput").focus(), 40);
      }

      document.getElementById("cancelDimModal").addEventListener("click", () => {
        document.getElementById("dimensionModal").classList.remove("open");
      });

      document.getElementById("confirmDimModal").addEventListener("click", () => {
        const rawLen = document.getElementById("dimLengthInput").value;
        const rawDx = document.getElementById("dimDxInput").value;
        const rawDy = document.getElementById("dimDyInput").value;

        const lenCm = parseInputToCm(rawLen);
        const dxCm = rawDx !== "" ? parseFloat(rawDx) * (state.unit === "mm" ? 0.1 : 1) : null;
        const dyCm = rawDy !== "" ? parseFloat(rawDy) * (state.unit === "mm" ? 0.1 : 1) : null;

        if (!lenCm && (dxCm === null || !Number.isFinite(dxCm)) && (dyCm === null || !Number.isFinite(dyCm))) {
          setStatus("请输入有效的正数尺寸");
          return;
        }

        pushHistory();
        const finalLenCm = lenCm || Math.hypot(dxCm || 0, dyCm || 0);
        const angle = (dxCm !== null || dyCm !== null)
          ? Math.atan2(dyCm || 0, dxCm || 0)
          : (state.activePolyline && typeof state.activePolyline.lastAngle === "number"
              ? state.activePolyline.lastAngle
              : 0);

        const basePoints = state.activePolyline && state.activePolyline.points.length > 0
          ? state.activePolyline.points
          : [{ x: 0, y: 0 }];

        const startPt = basePoints[basePoints.length - 1];
        const endPt = {
          x: startPt.x + Math.cos(angle) * cmToPx(finalLenCm),
          y: startPt.y + Math.sin(angle) * cmToPx(finalLenCm)
        };

        const nextPts = [...basePoints, endPt];
        state.activePolyline = {
          points: nextPts,
          lastAngle: angle
        };

        const displayNum = state.unit === "mm"
          ? (finalLenCm * 10).toFixed(1)
          : (Number.isInteger(finalLenCm) ? String(finalLenCm) : finalLenCm.toFixed(2));

        document.getElementById("dimensionModal").classList.remove("open");
        setStatus(`已按 ${displayNum} ${state.unit} 生成折线段，可继续点选或点完成`);
        syncUndoRedoButtons();
        render();
      });

      let dragState = null;

      canvas.addEventListener("pointerdown", (e) => {
        if (e.button !== 0 && e.pointerType === "mouse") return;
        const rect = canvas.getBoundingClientRect();
        const sx = e.clientX - rect.left;
        const sy = e.clientY - rect.top;
        const rawWorld = screenToWorld(sx, sy);
        const snappedWorld = applySnap(rawWorld);

        if (state.leftTool === "measure") {
          state.measurePoints.push(snappedWorld);
          if (state.measurePoints.length >= 2) {
            const a = state.measurePoints[state.measurePoints.length - 2];
            const b = state.measurePoints[state.measurePoints.length - 1];
            const distCm = pxToCm(Math.hypot(b.x - a.x, b.y - a.y));
            setStatus(`两点距离: ${formatLengthInCurrentUnit(distCm)}`);
          } else {
            setStatus("已选取测量起点，请点选第二个点");
          }
          render();
          return;
        }

        if (state.leftTool === "pointLine") {
          if (!state.activePolyline) {
            state.activePolyline = { points: [snappedWorld], lastAngle: 0 };
            setStatus("已放置折线起点，继续点选或双击输入长度");
          } else {
            const prev = state.activePolyline.points[state.activePolyline.points.length - 1];
            const angle = Math.atan2(snappedWorld.y - prev.y, snappedWorld.x - prev.x);
            state.activePolyline.points.push(snappedWorld);
            state.activePolyline.lastAngle = angle;
            const segCm = pxToCm(Math.hypot(snappedWorld.x - prev.x, snappedWorld.y - prev.y));
            setStatus(`已添加线段（${formatLengthInCurrentUnit(segCm)}），继续点选或点完成`);
          }
          render();
          return;
        }

        const piece = state.pieces[state.activePieceIndex];
        if (piece && piece.points.length > 0) {
          pushHistory();
          dragState = {
            lastWorld: snappedWorld
          };
        }
      });

      canvas.addEventListener("pointermove", (e) => {
        const rect = canvas.getBoundingClientRect();
        const sx = e.clientX - rect.left;
        const sy = e.clientY - rect.top;
        const rawWorld = screenToWorld(sx, sy);

        if (!dragState) {
          if (state.snapEnabled) {
            applySnap(rawWorld);
            render();
          }
          return;
        }

        const snapped = applySnap(rawWorld);
        const dx = snapped.x - dragState.lastWorld.x;
        const dy = snapped.y - dragState.lastWorld.y;

        const piece = state.pieces[state.activePieceIndex];
        if (piece) {
          piece.points = piece.points.map(p => ({ x: p.x + dx, y: p.y + dy }));
          piece.internalLines = (piece.internalLines || []).map(il => ({
            ...il,
            points: il.points.map(p => ({ x: p.x + dx, y: p.y + dy }))
          }));
        }
        dragState.lastWorld = snapped;
        render();
      });

      canvas.addEventListener("pointerup", () => {
        dragState = null;
      });

      canvas.addEventListener("dblclick", () => {
        if (state.leftTool === "pointLine") {
          openDimensionModal("折线工具 - 输入尺寸");
        }
      });

      function syncTopUnitButton() {
        document.getElementById("btnUnit").textContent = `单位:${state.unit}`;
      }

      function syncBottomButtons() {
        const fillBtn = document.getElementById("btnFill");
        fillBtn.textContent = state.fillEnabled ? "填色开" : "填色关";
        fillBtn.classList.toggle("fill-on", state.fillEnabled);

        const shadowBtn = document.getElementById("btnShadow");
        shadowBtn.textContent = state.shadowEnabled ? "影子开" : "影子关";
        shadowBtn.classList.toggle("shadow-on", state.shadowEnabled);

        const snapBtn = document.getElementById("btnSnap");
        const snapSub = document.getElementById("snapSubLabel");
        snapBtn.firstChild.textContent = state.snapEnabled ? "吸附开" : "吸附关";
        snapSub.textContent = String(state.snapValue);
        snapBtn.classList.toggle("snap-on", state.snapEnabled);

        const epBtn = document.getElementById("btnEndpoint");
        epBtn.textContent = state.endpointEnabled ? "端点" : "端点关";
        epBtn.classList.toggle("endpoint-on", state.endpointEnabled);

        syncUndoRedoButtons();
      }

      function syncAllUI() {
        syncTopUnitButton();
        syncBottomButtons();
        renderToolbars();
        document.getElementById("statusBanner").textContent = state.statusText;
      }

      resizeCanvas();
      centerActivePiece();
      syncAllUI();
      render();
    })();
  </script>
</body>
</html>