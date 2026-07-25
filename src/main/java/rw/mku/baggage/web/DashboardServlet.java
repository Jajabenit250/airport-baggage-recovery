package rw.mku.baggage.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import java.io.IOException;

/**
 * Renders the Supervisor Web Dashboard single-page web interface.
 */
public final class DashboardServlet extends HttpServlet {

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {
        resp.setContentType("text/html");
        resp.setCharacterEncoding("UTF-8");
        resp.getWriter().write(HTML_TEMPLATE);
    }

    private static final String HTML_TEMPLATE = """
        <!DOCTYPE html>
        <html lang="en">
        <head>
            <meta charset="UTF-8">
            <meta name="viewport" content="width=device-width, initial-scale=1.0">
            <title>Baggage Recovery Supervisor Dashboard — KGL Airport</title>
            <link rel="preconnect" href="https://fonts.googleapis.com">
            <link rel="preconnect" href="https://fonts.gstatic.com" crossorigin>
            <link href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700&family=JetBrains+Mono:wght@500;600;700&display=swap" rel="stylesheet">
            <style>
                :root {
                    --bg-void: #0B0E13;
                    --bg-panel: #12161D;
                    --bg-raised: #1A1F28;
                    --bg-hover: #222834;
                    --border-hairline: #262D38;
                    --text-ink: #E8EDF5;
                    --text-muted: #7E8B9F;
                    --text-faint: #505C6E;
                    --accent-cyan: #35D6E8;
                    --accent-dim: #1B7C88;
                    --color-green: #4ED07A;
                    --color-amber: #F2B441;
                    --color-red: #FF5C57;
                    --color-violet: #A78BFA;
                    --font-sans: 'Inter', system-ui, sans-serif;
                    --font-mono: 'JetBrains Mono', monospace;
                }
                * { box-sizing: border-box; margin: 0; padding: 0; }
                body {
                    background-color: var(--bg-void);
                    color: var(--text-ink);
                    font-family: var(--font-sans);
                    font-size: 13px;
                    line-height: 1.5;
                    min-height: 100vh;
                }
                header {
                    background-color: var(--bg-void);
                    border-bottom: 1px solid var(--border-hairline);
                    padding: 12px 24px;
                    display: flex;
                    justify-content: space-between;
                    align-items: center;
                }
                .brand {
                    font-family: var(--font-mono);
                    font-size: 14px;
                    font-weight: 700;
                    color: var(--accent-cyan);
                    letter-spacing: 1px;
                }
                .user-info {
                    display: flex;
                    align-items: center;
                    gap: 12px;
                }
                .btn {
                    background: var(--bg-raised);
                    color: var(--text-ink);
                    border: 1px solid var(--border-hairline);
                    padding: 6px 14px;
                    border-radius: 4px;
                    font-family: var(--font-sans);
                    font-size: 12px;
                    font-weight: 600;
                    cursor: pointer;
                    transition: all 0.15s ease;
                }
                .btn:hover { background: var(--bg-hover); border-color: var(--accent-dim); }
                .btn-accent { background: var(--accent-dim); color: #EAFEFF; border-color: var(--accent-cyan); }
                .btn-accent:hover { background: var(--accent-cyan); color: #000; }
                
                main { padding: 24px; max-width: 1400px; margin: 0 auto; }
                
                /* KPI Grid */
                .kpi-grid {
                    display: grid;
                    grid-template-columns: repeat(auto-fit, minmax(200px, 1fr));
                    gap: 16px;
                    margin-bottom: 24px;
                }
                .kpi-tile {
                    background: var(--bg-panel);
                    border: 1px solid var(--border-hairline);
                    border-radius: 6px;
                    padding: 16px;
                }
                .kpi-label { font-size: 11px; text-transform: uppercase; color: var(--text-muted); font-weight: 600; letter-spacing: 0.5px; }
                .kpi-val { font-family: var(--font-mono); font-size: 24px; font-weight: 700; margin-top: 4px; color: var(--text-ink); }
                .kpi-val.cyan { color: var(--accent-cyan); }
                .kpi-val.amber { color: var(--color-amber); }
                .kpi-val.red { color: var(--color-red); }
                .kpi-val.green { color: var(--color-green); }

                /* Filter Bar */
                .filter-bar {
                    background: var(--bg-panel);
                    border: 1px solid var(--border-hairline);
                    border-radius: 6px;
                    padding: 14px 18px;
                    display: flex;
                    flex-wrap: wrap;
                    gap: 12px;
                    align-items: center;
                    margin-bottom: 18px;
                }
                .input-field, .select-field {
                    background: var(--bg-raised);
                    color: var(--text-ink);
                    border: 1px solid var(--border-hairline);
                    padding: 8px 12px;
                    border-radius: 4px;
                    font-family: var(--font-mono);
                    font-size: 13px;
                    outline: none;
                }
                .input-field:focus, .select-field:focus { border-color: var(--accent-cyan); }
                .search-input { flex-grow: 1; min-width: 260px; }

                /* Table */
                .table-container {
                    background: var(--bg-panel);
                    border: 1px solid var(--border-hairline);
                    border-radius: 6px;
                    overflow: hidden;
                }
                table { width: 100%; border-collapse: collapse; text-align: left; }
                th {
                    background: var(--bg-raised);
                    color: var(--text-muted);
                    font-size: 11px;
                    text-transform: uppercase;
                    padding: 12px 16px;
                    border-bottom: 1px solid var(--border-hairline);
                }
                td { padding: 12px 16px; border-bottom: 1px solid var(--border-hairline); }
                tr:hover { background: var(--bg-hover); }
                .mono { font-family: var(--font-mono); }
                
                /* Status Pills */
                .pill {
                    display: inline-block;
                    padding: 3px 8px;
                    border-radius: 12px;
                    font-size: 11px;
                    font-weight: 600;
                    text-transform: uppercase;
                }
                .pill-REPORTED { background: rgba(242, 180, 65, 0.2); color: var(--color-amber); }
                .pill-LOCATED, .pill-IN_CUSTODY { background: rgba(167, 139, 250, 0.2); color: var(--color-violet); }
                .pill-READY_FOR_RELEASE { background: rgba(53, 214, 232, 0.2); color: var(--accent-cyan); }
                .pill-RELEASED, .pill-CLOSED { background: rgba(78, 208, 122, 0.2); color: var(--color-green); }

                /* Modal */
                .modal-overlay {
                    position: fixed; top:0; left:0; right:0; bottom:0;
                    background: rgba(0,0,0,0.7);
                    display: flex; justify-content: center; align-items: center;
                    z-index: 1000; opacity: 0; pointer-events: none; transition: opacity 0.2s ease;
                }
                .modal-overlay.active { opacity: 1; pointer-events: auto; }
                .modal {
                    background: var(--bg-panel);
                    border: 1px solid var(--border-hairline);
                    border-radius: 8px;
                    width: 540px; max-width: 90vw; max-height: 85vh;
                    display: flex; flex-direction: column; overflow: hidden;
                }
                .modal-header { padding: 16px 20px; border-bottom: 1px solid var(--border-hairline); display: flex; justify-content: space-between; align-items: center; }
                .modal-body { padding: 20px; overflow-y: auto; }
                .timeline-item { border-left: 2px solid var(--accent-cyan); padding-left: 14px; margin-bottom: 16px; position: relative; }
                .timeline-title { font-weight: 600; }
                .timeline-sub { font-size: 12px; color: var(--text-muted); }
            </style>
        </head>
        <body>
            <header>
                <div class="brand">RAMP CONTROL &nbsp;|&nbsp; KGL AIRPORT SUPERVISOR DASHBOARD</div>
                <div class="user-info">
                    <span id="userBadge" class="mono">Guest</span>
                    <button id="loginBtn" class="btn btn-accent" onclick="showAuthModal()">Sign In</button>
                    <button id="exportBtn" class="btn" onclick="exportCases()">Export CSV</button>
                </div>
            </header>

            <main>
                <div class="kpi-grid">
                    <div class="kpi-tile"><div class="kpi-label">Total Cases</div><div id="kpiTotal" class="kpi-val">0</div></div>
                    <div class="kpi-tile"><div class="kpi-label">Open Workload</div><div id="kpiOpen" class="kpi-val cyan">0</div></div>
                    <div class="kpi-tile"><div class="kpi-label">Overdue Searches</div><div id="kpiOverdue" class="kpi-val red">0</div></div>
                    <div class="kpi-tile"><div class="kpi-label">Released Bags</div><div id="kpiReleased" class="kpi-val green">0</div></div>
                    <div class="kpi-tile"><div class="kpi-label">Avg Recovery</div><div id="kpiAvgHours" class="kpi-val amber">—</div></div>
                </div>

                <div class="filter-bar">
                    <input type="text" id="searchInput" class="input-field search-input" placeholder="Search by case ref, bag tag, passenger or locator…" onkeyup="debounceSearch()">
                    <select id="statusSelect" class="select-field" onchange="loadCases()">
                        <option value="ANY">Any Status</option>
                        <option value="REPORTED">Reported</option>
                        <option value="LOCATED">Located</option>
                        <option value="IN_CUSTODY">In Custody</option>
                        <option value="READY_FOR_RELEASE">Ready For Release</option>
                        <option value="RELEASED">Released</option>
                        <option value="CLOSED">Closed</option>
                    </select>
                    <select id="prioritySelect" class="select-field" onchange="loadCases()">
                        <option value="ANY">Any Priority</option>
                        <option value="CRITICAL">Critical</option>
                        <option value="HIGH">High</option>
                        <option value="STANDARD">Standard</option>
                        <option value="LOW">Low</option>
                    </select>
                    <button class="btn" onclick="loadCases()">Refresh</button>
                </div>

                <div class="table-container">
                    <table>
                        <thead>
                            <tr>
                                <th>Case Ref</th>
                                <th>Bag Tag</th>
                                <th>Passenger</th>
                                <th>Flight</th>
                                <th>Status</th>
                                <th>Priority</th>
                                <th>Reported</th>
                                <th>Actions</th>
                            </tr>
                        </thead>
                        <tbody id="casesBody">
                            <tr><td colspan="8" style="text-align:center; padding: 24px; color: var(--text-muted);">Sign in to view operational baggage cases.</td></tr>
                        </tbody>
                    </table>
                </div>
            </main>

            <!-- Auth Modal -->
            <div id="authModal" class="modal-overlay">
                <div class="modal">
                    <div class="modal-header">
                        <span style="font-weight:700; font-family:var(--font-mono)">Supervisor Sign In</span>
                        <button class="btn" onclick="hideAuthModal()">✕</button>
                    </div>
                    <div class="modal-body">
                        <form onsubmit="handleLogin(event)">
                            <div style="margin-bottom:12px;">
                                <label class="kpi-label">Username</label>
                                <input type="text" id="usernameInput" class="input-field" style="width:100%; margin-top:4px;" value="c.uwase">
                            </div>
                            <div style="margin-bottom:16px;">
                                <label class="kpi-label">Password</label>
                                <input type="password" id="passwordInput" class="input-field" style="width:100%; margin-top:4px;" value="Baggage#2026">
                            </div>
                            <div id="authError" style="color:var(--color-red); margin-bottom:12px; display:none;"></div>
                            <button type="submit" class="btn btn-accent" style="width:100%;">Sign In</button>
                        </form>
                    </div>
                </div>
            </div>

            <!-- Custody Modal -->
            <div id="custodyModal" class="modal-overlay">
                <div class="modal">
                    <div class="modal-header">
                        <span id="custodyRefTitle" class="mono" style="font-weight:700">Custody Chain</span>
                        <button class="btn" onclick="hideCustodyModal()">✕</button>
                    </div>
                    <div class="modal-body" id="custodyTimelineBody">
                        Loading timeline…
                    </div>
                </div>
            </div>

            <script>
                let searchTimer = null;
                function debounceSearch() {
                    clearTimeout(searchTimer);
                    searchTimer = setTimeout(loadCases, 280);
                }

                async function checkAuth() {
                    try {
                        const res = await fetch('/auth');
                        const data = await res.json();
                        if (data.authenticated) {
                            document.getElementById('userBadge').innerText = data.username + ' (' + data.role + ')';
                            document.getElementById('loginBtn').innerText = 'Sign Out';
                            document.getElementById('loginBtn').onclick = handleLogout;
                            loadStats();
                            loadCases();
                        } else {
                            showAuthModal();
                        }
                    } catch (e) { console.error(e); }
                }

                function showAuthModal() { document.getElementById('authModal').classList.add('active'); }
                function hideAuthModal() { document.getElementById('authModal').classList.remove('active'); }

                async function handleLogin(e) {
                    e.preventDefault();
                    const u = document.getElementById('usernameInput').value;
                    const p = document.getElementById('passwordInput').value;
                    const err = document.getElementById('authError');
                    err.style.display = 'none';
                    try {
                        const res = await fetch('/auth', {
                            method: 'POST',
                            headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
                            body: 'username=' + encodeURIComponent(u) + '&password=' + encodeURIComponent(p)
                        });
                        const data = await res.json();
                        if (res.ok && data.success) {
                            hideAuthModal();
                            checkAuth();
                        } else {
                            err.innerText = data.error || 'Authentication failed';
                            err.style.display = 'block';
                        }
                    } catch (ex) {
                        err.innerText = 'Server error';
                        err.style.display = 'block';
                    }
                }

                async function handleLogout() {
                    await fetch('/auth/logout', { method: 'POST' });
                    location.reload();
                }

                async function loadStats() {
                    try {
                        const res = await fetch('/api/stats');
                        if (!res.ok) return;
                        const s = await res.json();
                        document.getElementById('kpiTotal').innerText = s.totalCases;
                        document.getElementById('kpiOpen').innerText = s.openCases;
                        document.getElementById('kpiOverdue').innerText = s.overdueCount;
                        document.getElementById('kpiReleased').innerText = s.releasedCases;
                        document.getElementById('kpiAvgHours').innerText = s.avgRecoveryHours ? s.avgRecoveryHours + 'h' : '—';
                    } catch (e) { }
                }

                async function loadCases() {
                    const q = document.getElementById('searchInput').value;
                    const st = document.getElementById('statusSelect').value;
                    const pr = document.getElementById('prioritySelect').value;
                    
                    const url = '/api/cases?query=' + encodeURIComponent(q) + '&status=' + encodeURIComponent(st) + '&priority=' + encodeURIComponent(pr);
                    try {
                        const res = await fetch(url);
                        if (!res.ok) return;
                        const cases = await res.json();
                        const tbody = document.getElementById('casesBody');
                        if (cases.length === 0) {
                            tbody.innerHTML = '<tr><td colspan="8" style="text-align:center; padding: 24px; color: var(--text-muted);">No cases match the specified criteria.</td></tr>';
                            return;
                        }
                        tbody.innerHTML = cases.map(c => `
                            <tr>
                                <td class="mono" style="font-weight:700; color:var(--accent-cyan);">${c.reference}</td>
                                <td class="mono">${c.tag}</td>
                                <td>${c.passenger}</td>
                                <td class="mono">${c.flight}</td>
                                <td><span class="pill pill-${c.status}">${c.statusLabel}</span></td>
                                <td class="mono">${c.priority}</td>
                                <td class="mono">${new Date(c.reportedAt).toLocaleDateString()}</td>
                                <td>
                                    <button class="btn" onclick="showCustody('${c.reference}')">Timeline</button>
                                </td>
                            </tr>
                        `).join('');
                    } catch (e) { }
                }

                async function showCustody(ref) {
                    document.getElementById('custodyRefTitle').innerText = 'Custody Chain: ' + ref;
                    const body = document.getElementById('custodyTimelineBody');
                    body.innerHTML = 'Loading timeline…';
                    document.getElementById('custodyModal').classList.add('active');
                    try {
                        const res = await fetch('/api/cases/' + ref);
                        if (!res.ok) { body.innerText = 'Failed to load details'; return; }
                        const d = await res.json();
                        if (!d.custody || d.custody.length === 0) {
                            body.innerHTML = '<div style="color:var(--text-muted)">No custody transfers recorded yet.</div>';
                            return;
                        }
                        body.innerHTML = d.custody.map(l => `
                            <div class="timeline-item">
                                <div class="timeline-title">${l.toCustodian} &nbsp;·&nbsp; <span class="mono" style="color:var(--accent-cyan);">${l.location}</span></div>
                                <div class="timeline-sub mono">Device: ${l.device} &nbsp;·&nbsp; ${new Date(l.time).toLocaleString()}</div>
                                ${l.note ? '<div style="margin-top:4px; font-style:italic; color:var(--text-muted);">' + l.note + '</div>' : ''}
                            </div>
                        `).join('');
                    } catch (e) { body.innerText = 'Error loading details'; }
                }

                function hideCustodyModal() { document.getElementById('custodyModal').classList.remove('active'); }

                function exportCases() {
                    window.location.href = '/api/export/cases';
                }

                window.onload = checkAuth;
            </script>
        </body>
        </html>
        """;
}
