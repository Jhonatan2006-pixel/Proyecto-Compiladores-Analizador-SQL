const sqlInput = document.getElementById("sqlInput");
const highlighted = document.getElementById("highlighted");
const result = document.getElementById("result");
const analyzeBtn = document.getElementById("analyzeBtn");
const runBtn = document.getElementById("runBtn");
const viewErrorsBtn = document.getElementById("viewErrorsBtn");
const clearBtn = document.getElementById("clearBtn");
const exampleBtn = document.getElementById("exampleBtn");
const errorTableBody = document.getElementById("errorTableBody");
const errorCard = document.getElementById("errorCard");
const fileInput = document.getElementById("fileInput");
const fileName = document.getElementById("fileName");
const outputTables = document.getElementById("outputTables");

let fileLoaded = false;
let lastAnalysisData = null;
let lastRawText = "";
let lastErrors = [];

function escapeHtml(text) {
  return String(text ?? "")
    .replace(/&/g, "&amp;")
    .replace(/</g, "&lt;")
    .replace(/>/g, "&gt;");
}

function syncEditor() {
  highlighted.innerHTML = sqlInput.value ? escapeHtml(sqlInput.value) : "&nbsp;";
  highlighted.scrollTop = sqlInput.scrollTop;
  highlighted.scrollLeft = sqlInput.scrollLeft;
}

function setLoadedFileName(name) {
  fileName.textContent = name || "Ningún archivo seleccionado";
}

function show(el) { if (el) el.classList.remove("hidden"); }
function hide(el) { if (el) el.classList.add("hidden"); }

function resetActionButtons() {
  hide(runBtn);
  hide(viewErrorsBtn);
}

function resetErrorTable() {
  errorTableBody.innerHTML = `<tr><td colspan="7">Aún no se ha realizado ningún análisis.</td></tr>`;
  hide(errorCard);
}

function clearOutputTables() {
  outputTables.innerHTML = `<p class="muted">Aquí aparecerán los resultados de las consultas SELECT cuando presione <b>Correr consulta</b>.</p>`;
}

function buildHighlightedText(text, errors) {
  const lines = text.split("\n");
  const errorMap = {};

  errors.forEach(err => {
    if (!errorMap[err.line]) errorMap[err.line] = [];
    errorMap[err.line].push(err);
  });

  return lines.map((line, index) => {
    const lineNumber = index + 1;
    const safeLine = escapeHtml(line);
    if (!errorMap[lineNumber]) return safeLine;

    const firstError = errorMap[lineNumber][0];
    const lineClass = firstError.type && firstError.type.toLowerCase().includes("léx")
      ? "error-line-lexico"
      : "error-line-sintactico";

    if (firstError.errorChar === ";") {
      return `<span class="${lineClass}">${safeLine}<span class="hint-inline"> ⟵ aquí falta ; </span></span>`;
    }

    let pos = Math.max(0, (firstError.column || 1) - 1);
    if (pos >= line.length) pos = Math.max(0, line.length - 1);

    const before = escapeHtml(line.substring(0, pos));
    const current = escapeHtml(line.charAt(pos));
    const after = escapeHtml(line.substring(pos + 1));
    const markClass = firstError.type && firstError.type.toLowerCase().includes("léx")
      ? "error-highlight"
      : "error-marker";

    return `<span class="${lineClass}">${before}<span class="${markClass}">${current}</span>${after}</span>`;
  }).join("\n");
}

async function analyzeSingleText(rawText) {
  const response = await fetch("/validate", {
    method: "POST",
    headers: { "Content-Type": "text/plain;charset=UTF-8" },
    body: rawText
  });
  return await response.json();
}

function normalizeErrors(data) {
  if (Array.isArray(data.errors) && data.errors.length > 0) {
    return data.errors.map((err, idx) => ({
      index: idx + 1,
      type: err.type || "sintáctico",
      line: err.line || 1,
      column: err.column || 1,
      errorChar: err.errorChar || "-",
      message: err.message || "Error",
      suggestion: err.suggestion || "Revise la sentencia."
    }));
  }

  return [{
    index: 1,
    type: data.type || "sintáctico",
    line: data.line || 1,
    column: data.column || 1,
    errorChar: data.errorChar || "-",
    message: data.message || "Error",
    suggestion: data.suggestion || "Revise la sentencia."
  }];
}

function fillErrorTable(errors, rawText) {
  errorTableBody.innerHTML = errors.map(err => `
    <tr>
      <td>${err.index}</td>
      <td>${escapeHtml(err.type)}</td>
      <td>${err.line}</td>
      <td>${err.column}</td>
      <td>${escapeHtml(err.errorChar)}</td>
      <td>${escapeHtml(err.message)}</td>
      <td>${escapeHtml(err.suggestion)}</td>
    </tr>`).join("");

  highlighted.innerHTML = buildHighlightedText(rawText, errors);
}

function renderValidStructure(data, rawText) {
  lastAnalysisData = data;
  lastRawText = rawText;
  lastErrors = [];

  result.innerHTML = `
    <span class="ok">✅ Estructura válida</span>\n
    El archivo fue analizado correctamente. No se encontraron errores léxicos ni sintácticos.\n
    Ahora puede presionar el botón <b>Correr consulta</b> para ejecutar las sentencias SQL.
  `;

  errorTableBody.innerHTML = `
    <tr>
      <td>1</td>
      <td>Válido</td>
      <td>-</td>
      <td>-</td>
      <td>-</td>
      <td>Estructura válida</td>
      <td>La sentencia cumple con la gramática definida.</td>
    </tr>`;

  hide(errorCard);
  show(runBtn);
  hide(viewErrorsBtn);
  highlighted.innerHTML = escapeHtml(rawText);
  clearOutputTables();
}

function renderInvalidStructure(errors, rawText) {
  lastAnalysisData = null;
  lastRawText = rawText;
  lastErrors = errors;

  result.innerHTML = `
    <span class="error-sintactico">❌ Estructura inválida</span>\n
    Se encontraron ${errors.length} error(es) léxicos o sintácticos.\n
    Presione <b>Ver errores</b> para mostrar el detalle en la tabla.
  `;

  errorTableBody.innerHTML = `<tr><td colspan="7">Hay errores disponibles. Presione el botón <b>Ver errores</b>.</td></tr>`;
  hide(errorCard);
  hide(runBtn);
  show(viewErrorsBtn);
  clearOutputTables();
  highlighted.innerHTML = buildHighlightedText(rawText, errors);
}

async function runLastAnalysis() {
  if (!lastAnalysisData) {
    result.innerHTML = `<span class="error-sintactico">Primero debe analizar una estructura válida.</span>`;
    return;
  }

  result.textContent = "Ejecutando consulta...";
  clearOutputTables();

  try {
    const response = await fetch("/execute", {
      method: "POST",
      headers: { "Content-Type": "text/plain;charset=UTF-8" },
      body: lastRawText
    });
    const data = await response.json();

    if (data.ok) {
      result.innerHTML = `<span class="ok">✅ Consulta ejecutada correctamente</span>`;
      show(errorCard);
      renderExecutionSummary(data, lastRawText);
      renderOutputTables(data);
    } else {
      const errors = normalizeErrors(data);
      renderInvalidStructure(errors, lastRawText);
      show(errorCard);
      fillErrorTable(errors, lastRawText);
    }
  } catch (error) {
    result.textContent = "Error al conectar con el servidor.";
  }
}

function renderExecutionSummary(data, rawText) {
  errorTableBody.innerHTML = `
    <tr>
      <td>1</td>
      <td>Válido</td>
      <td>-</td>
      <td>-</td>
      <td>-</td>
      <td>Consulta procesada correctamente</td>
      <td>Se ejecutó en el motor de base de datos simulado.</td>
    </tr>`;
  highlighted.innerHTML = escapeHtml(rawText);
}

function renderOutputTables(data) {
  const tables = Array.isArray(data.tables) ? data.tables : [];
  const messages = Array.isArray(data.messages) ? data.messages : [];

  let html = "";

  if (messages.length) {
    html += `<div class="success-list">${messages.map(m => `<div>✅ ${escapeHtml(m)}</div>`).join("")}</div>`;
  }

  if (!tables.length) {
    outputTables.innerHTML = html || `<p class="muted">La estructura es válida y se ejecutó, pero no generó tabla porque no hay SELECT con resultado.</p>`;
    return;
  }

  html += tables.map((table, index) => {
    const cols = table.columns || [];
    const rows = table.rows || [];
    return `
      <div class="query-result">
        <h3>Resultado ${index + 1}</h3>
        <code>${escapeHtml(table.statement || "SELECT")}</code>
        <div class="table-scroll">
          <table class="data-table">
            <thead>
              <tr>${cols.map(c => `<th>${escapeHtml(c)}</th>`).join("")}</tr>
            </thead>
            <tbody>
              ${rows.length ? rows.map(r => `<tr>${r.map(v => `<td>${escapeHtml(v)}</td>`).join("")}</tr>`).join("") : `<tr><td colspan="${Math.max(cols.length, 1)}">Sin filas para mostrar.</td></tr>`}
            </tbody>
          </table>
        </div>
      </div>`;
  }).join("");

  outputTables.innerHTML = html;
}

fileInput.addEventListener("change", (event) => {
  const file = event.target.files[0];
  if (!file) {
    setLoadedFileName("");
    fileLoaded = false;
    return;
  }

  setLoadedFileName(file.name);
  fileLoaded = true;
  const reader = new FileReader();

  reader.onload = function(e) {
    sqlInput.value = e.target.result || "";
    syncEditor();
    result.textContent = `Archivo cargado: ${file.name}`;
    errorTableBody.innerHTML = `<tr><td colspan="7">Archivo cargado correctamente. Presione Analizar estructura para validar.</td></tr>`;
    resetActionButtons();
    hide(errorCard);
    clearOutputTables();
  };

  reader.onerror = function() {
    result.textContent = "No se pudo leer el archivo.";
    resetErrorTable();
    resetActionButtons();
    clearOutputTables();
  };

  reader.readAsText(file, "UTF-8");
});

sqlInput.addEventListener("input", () => {
  syncEditor();
  resetActionButtons();
});

sqlInput.addEventListener("scroll", () => {
  highlighted.scrollTop = sqlInput.scrollTop;
  highlighted.scrollLeft = sqlInput.scrollLeft;
});

analyzeBtn.addEventListener("click", async () => {
  const rawText = sqlInput.value;
  const text = rawText.trim();

  if (!text) {
    result.textContent = "Por favor, ingresa una sentencia SQL o carga un archivo.";
    errorTableBody.innerHTML = `<tr><td colspan="7">No hay datos para analizar.</td></tr>`;
    highlighted.innerHTML = "&nbsp;";
    resetActionButtons();
    clearOutputTables();
    return;
  }

  result.textContent = "Analizando estructura...";
  resetActionButtons();
  hide(errorCard);
  clearOutputTables();

  try {
    const data = await analyzeSingleText(rawText);

    if (data.ok) {
      renderValidStructure(data, rawText);
    } else {
      const errors = normalizeErrors(data);
      renderInvalidStructure(errors, rawText);
    }
  } catch (error) {
    result.textContent = "Error al conectar con el servidor.";
    errorTableBody.innerHTML = `<tr><td colspan="7">No se pudo obtener respuesta del servidor.</td></tr>`;
    resetActionButtons();
    clearOutputTables();
  }
});

runBtn.addEventListener("click", runLastAnalysis);

viewErrorsBtn.addEventListener("click", () => {
  if (!lastErrors.length) return;
  show(errorCard);
  fillErrorTable(lastErrors, lastRawText);
});

clearBtn.addEventListener("click", () => {
  sqlInput.value = "";
  fileInput.value = "";
  setLoadedFileName("");
  fileLoaded = false;
  lastAnalysisData = null;
  lastRawText = "";
  lastErrors = [];
  result.textContent = "Esperando análisis...";
  resetErrorTable();
  resetActionButtons();
  clearOutputTables();
  highlighted.innerHTML = "&nbsp;";
});

exampleBtn.addEventListener("click", () => {
  sqlInput.value = `CREATE DATABASE final;
USE final;

CREATE TABLE estudiantes (id INT, nombre VARCHAR(50), edad INT, score DECIMAL(10,2));
INSERT INTO estudiantes(id, nombre, edad, score) VALUES (1, 'Juan', 20, 85.50);
INSERT INTO estudiantes(id, nombre, edad, score) VALUES (2, 'Ana', 22, 90.00);
UPDATE estudiantes SET score = 88.00 WHERE id = 1;
SELECT * FROM estudiantes;`;

  fileLoaded = false;
  setLoadedFileName("");
  lastAnalysisData = null;
  lastRawText = "";
  lastErrors = [];
  syncEditor();
  result.textContent = "Ejemplo cargado.";
  errorTableBody.innerHTML = `<tr><td colspan="7">El ejemplo fue cargado. Presione Analizar estructura para validar.</td></tr>`;
  resetActionButtons();
  hide(errorCard);
  clearOutputTables();
});

syncEditor();
setLoadedFileName("");
resetActionButtons();
clearOutputTables();
