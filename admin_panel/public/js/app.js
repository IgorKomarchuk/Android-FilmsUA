import { initializeApp } from "firebase/app";
import { getAuth, onAuthStateChanged, signInWithEmailAndPassword, signOut } from "firebase/auth";
import { getFirestore, collection, query, orderBy, documentId, startAfter, limit, getDocsFromServer as getDocs, getDocFromServer as getDoc, doc, updateDoc, setDoc, addDoc, deleteDoc, getCountFromServer } from "firebase/firestore";

// --- CONFIGURATION ---
const firebaseConfig = {
    apiKey: "AIzaSyBRIiAljscxSV3sUBBXRpCBVV6a-bGccCI",
    authDomain: "ma-films.firebaseapp.com",
    projectId: "ma-films",
    storageBucket: "ma-films.firebasestorage.app",
    messagingSenderId: "773613354834",
    appId: "1:773613354834:web:9ff64bef4e261947cac48b"
};

// --- INITIALIZATION ---
const app = initializeApp(firebaseConfig);
const auth = getAuth(app);
const db = getFirestore(app);

// --- STATE MANAGEMENT ---
const state = {
    currentPage: 'dashboard',
    user: null,
    editingId: null,
    editorVersion: 0,
    viewVersion: 0,
    reads: new Map(),
    quotaUntil: 0,
    audit: {},
    categories: [],
    movies: [] // Cache movies for search/analytics
};

// --- DOM ELEMENTS ---
const elements = {
    loginOverlay: document.getElementById('login-overlay'),
    loginForm: document.getElementById('login-form'),
    refreshBtn: document.getElementById('refresh-page'),
    logoutBtn: document.getElementById('logout-btn'),
    navItems: document.querySelectorAll('.sidebar-nav li'),
    pageTitle: document.getElementById('page-title'),
    contentLoader: document.getElementById('content-loader'),
    userEmail: document.getElementById('current-user-email'),
    modalOverlay: document.getElementById('modal-overlay'),
    modalTitle: document.getElementById('modal-title'),
    modalForm: document.getElementById('modal-form'),
    modalFormContent: document.getElementById('modal-form-content'),
    closeModalBtn: document.getElementById('close-modal'),
    cancelModalBtn: document.getElementById('cancel-modal')
};

// --- CORE FUNCTIONS ---

const init = async () => {
    onAuthStateChanged(auth, async (user) => {
        state.user = user;
        elements.refreshBtn.disabled = true;
        state.reads = new Map();
        state.quotaUntil = 0;
        state.viewVersion++;
        state.categories = [];
        invalidateMovies();
        closeModal();
        elements.modalFormContent.innerHTML = '';
        elements.contentLoader.innerHTML = '';
        elements.userEmail.innerText = user?.email || '';
        if (user) {
            elements.loginOverlay.classList.add('hidden');
            return navigateTo('dashboard');
        }
        elements.loginOverlay.classList.remove('hidden');
    });

    elements.refreshBtn.addEventListener('click', () => {
        if (!state.user || elements.refreshBtn.disabled) return;
        const page = state.currentPage;
        if (page === 'settings') state.reads.delete('settings');
        else {
            state.reads.delete('categories');
            if (page === 'movies') invalidateMovies(false);
            if (page === 'dashboard') {
                state.reads.delete('count');
                state.audit = {};
            }
        }
        return renderPage(page);
    });

    elements.navItems.forEach(item => {
        item.addEventListener('click', () => {
            const page = item.getAttribute('data-page');
            navigateTo(page);
        });
    });

    elements.closeModalBtn.onclick = closeModal;
    elements.cancelModalBtn.onclick = closeModal;
    elements.modalForm.onsubmit = handleSaveMovie;

    elements.loginForm.addEventListener('submit', async (e) => {
        e.preventDefault();
        const email = document.getElementById('login-email').value;
        const pass = document.getElementById('login-password').value;
        try {
            await signInWithEmailAndPassword(auth, email, pass);
        } catch (error) {
            console.error(error);
        }
    });

    elements.logoutBtn.addEventListener('click', () => signOut(auth));
};

// Keep only the active admin's handful of page reads in memory. No timers,
// persistent cache or automatic retries. A pending request is shared too.
const freshnessMs = 60_000;
const quotaMessage = 'Квота чтения исчерпана. Повторите позже.';

const readFromServer = async load => {
    const session = state.reads;
    if (Date.now() < state.quotaUntil) throw new Error(quotaMessage);
    try {
        return await load();
    } catch (error) {
        if (error.code === 'resource-exhausted' && session === state.reads) {
            state.quotaUntil = Date.now() + freshnessMs;
            throw new Error(quotaMessage);
        }
        throw error;
    }
};

const sharedRead = (key, load) => {
    const reads = state.reads;
    const current = reads.get(key);
    if (current && Date.now() < current.expires) return current.promise;
    const entry = { expires: Infinity };
    entry.promise = readFromServer(load).then(result => {
        entry.expires = Date.now() + freshnessMs;
        return result;
    }, error => {
        if (reads.get(key) === entry) reads.delete(key);
        throw error;
    });
    reads.set(key, entry);
    return entry.promise;
};

const invalidateMovies = (countChanged = true) => {
    state.reads.delete('movies');
    if (countChanged) state.reads.delete('count');
    state.movies = [];
    state.audit = {};
};

const refreshCategories = async (version = state.viewVersion) => {
    const snap = await sharedRead('categories', () => getDocs(collection(db, 'categories')));
    if (version === state.viewVersion) {
        state.categories = snap.docs.map(d => ({ ...d.data(), id: d.id }));
    }
};

const navigateTo = (page) => {
    if (!state.user) return;
    state.currentPage = page;
    elements.navItems.forEach(item => {
        item.classList.toggle('active', item.getAttribute('data-page') === page);
    });

    const titles = {
        dashboard: 'Обзор Системы',
        movies: 'Библиотека Фильмов',
        categories: 'Категории Жанров',
        ads: 'Управление Рекламой',
        notifications: 'Push-Уведомления',
        settings: 'Настройки Системы'
    };
    elements.pageTitle.innerText = titles[page] || 'Фильмы Online';
    return renderPage(page);
};

const renderPage = async (page) => {
    const version = ++state.viewVersion;
    elements.refreshBtn.disabled = true;
    elements.contentLoader.innerHTML = '<div class="loading-spinner"><div class="spinner"></div></div>';
    try {
        if (['dashboard', 'movies', 'categories'].includes(page)) {
            await refreshCategories(version);
            if (version !== state.viewVersion) return;
        }
        switch(page) {
            case 'dashboard': await renderDashboard(version); break;
            case 'movies': await renderMoviesList(version); break;
            case 'categories': renderCategories(); break;
            case 'settings': await renderSettings(version); break;
            default:
                elements.contentLoader.innerHTML = `<div class="empty-state"><h3>Модуль "${page}" находится в разработке...</h3></div>`;
        }
    } catch (error) {
        if (version !== state.viewVersion) return;
        elements.contentLoader.innerHTML = `<p class="error">Ошибка загрузки: ${escapeHtml(error.message)}</p>`;
    } finally {
        if (version === state.viewVersion) elements.refreshBtn.disabled = false;
    }
};

// --- PAGE MODULES ---

const renderDashboard = async version => {
    const moviesCount = await sharedRead('count', () => getCountFromServer(collection(db, 'movies')));
    if (version !== state.viewVersion) return;

    elements.contentLoader.innerHTML = `
            <div class="dashboard-grid">
                <div class="stat-card glass-container">
                    <div class="stat-card-header">
                        <div class="stat-icon-wrapper"><ion-icon name="film"></ion-icon></div>
                        <span class="status-badge">Media Asset</span>
                    </div>
                    <div class="stat-info">
                        <h3>${moviesCount.data().count}</h3>
                        <p>Total Production Units</p>
                    </div>
                </div>
                <div class="stat-card glass-container">
                    <div class="stat-card-header">
                        <div class="stat-icon-wrapper" style="background:rgba(99,102,241,0.2); color:#818cf8;"><ion-icon name="pulse"></ion-icon></div>
                        <span class="status-badge" style="color:#818cf8; border-color:rgba(99,102,241,0.2);">Real-time</span>
                    </div>
                    <div class="stat-info">
                        <h3>460K+</h3>
                        <p>Active System Nodes</p>
                    </div>
                </div>
                <div class="stat-card glass-container">
                    <div class="stat-card-header">
                        <div class="stat-icon-wrapper" style="background:rgba(34,211,238,0.2); color:#22d3ee;"><ion-icon name="layers"></ion-icon></div>
                        <span class="status-badge">Schema</span>
                    </div>
                    <div class="stat-info">
                        <h3>${state.categories.length}</h3>
                        <p>Managed Clusters</p>
                    </div>
                </div>
            </div>
            <div class="dashboard-grid" style="margin-top: 2rem; grid-template-columns: 1fr;">
                <div class="stat-card glass-container" style="flex-direction: row; justify-content: space-between; align-items: center; padding: 1.5rem 2rem;">
                    <div class="stat-info">
                        <h3 style="font-size: 1.5rem;">Проверка ссылок</h3>
                        <p>До 100 ссылок за запуск, без удаления. Воспроизведение не проверяется. «Обновить» сбрасывает позицию проверки.</p>
                    </div>
                    <button class="btn-primary" id="btn-run-cleaner" style="background: linear-gradient(135deg, #ef4444 0%, #f43f5e 100%);">
                        <ion-icon name="search" style="margin-right: 6px;"></ion-icon> Запустить проверку
                    </button>
                </div>
            </div>
            <div class="chart-container glass-container">
                <canvas id="analyticsChart"></canvas>
            </div>
        `;
    renderChart();

    const clnBtn = document.getElementById('btn-run-cleaner');
    clnBtn.addEventListener('click', runCleanerLocal);
    clnBtn.innerText = auditLabel();
};

const auditLabel = () => state.audit.next ? 'Проверить следующие 100' : 'Проверить до 100 фильмов';

const runCleanerLocal = async () => {
    const audit = state.audit;
    const version = state.viewVersion;
    if (!state.user || audit.running || !confirm(auditLabel() + '? Данные не изменятся.')) return;
    const btn = document.getElementById('btn-run-cleaner');
    audit.running = true;
    btn.disabled = true;
    btn.innerText = 'Проверка…';
    try {
        const pageSize = 100;
        // Reuse the previous lookahead rather than charging for that row twice.
        const constraints = [orderBy(documentId())];
        if (audit.next) constraints.push(startAfter(audit.next));
        constraints.push(limit(audit.next ? pageSize : pageSize + 1));
        const snap = await readFromServer(() => getDocs(query(collection(db, 'movies'), ...constraints)));
        if (version !== state.viewVersion || audit !== state.audit) return;
        const docs = audit.next ? [audit.next, ...snap.docs] : snap.docs;
        const page = docs.slice(0, pageSize);
        const invalid = page.filter(item => !parseVideoSource(editorSource(item.data())));
        audit.next = docs[pageSize];
        alert([
            'Проверено ссылок на этой странице: ' + page.length + '. Требуют проверки: ' + invalid.length + '.',
            invalid.length ? 'Примеры ID: ' + invalid.slice(0, 20).map(item => item.id).join(', ') : '',
            audit.next ? 'Это только часть каталога. Для продолжения запустите следующую проверку.' : 'Конец каталога.',
            'Воспроизведение не проверялось. Данные не изменены.',
        ].filter(Boolean).join('\n'));
    } catch (error) {
        if (version === state.viewVersion && audit === state.audit) {
            alert('Проверка прервана. Данные не изменены. ' + error.message);
        }
    } finally {
        audit.running = false;
        btn.disabled = false;
        btn.innerText = auditLabel();
    }
};

const renderChart = async () => {
    const ctx = document.getElementById('analyticsChart').getContext('2d');
    
    // Aggregate data for chart (simulated distribution)
    const labels = state.categories.map(c => c.name || c.category_name).slice(0, 6);
    const data = labels.map(() => Math.floor(Math.random() * 100) + 20);

    new Chart(ctx, {
        type: 'bar',
        data: {
            labels: labels,
            datasets: [{
                label: 'Movie Capacity by Category',
                data: data,
                backgroundColor: 'rgba(34, 211, 238, 0.5)',
                borderColor: '#22d3ee',
                borderWidth: 2,
                borderRadius: 8
            }]
        },
        options: {
            responsive: true,
            maintainAspectRatio: false,
            plugins: {
                legend: { labels: { color: '#94a3b8', font: { family: 'Inter' } } }
            },
            scales: {
                y: { grid: { color: 'rgba(255,255,255,0.05)' }, ticks: { color: '#94a3b8' } },
                x: { grid: { display: false }, ticks: { color: '#94a3b8' } }
            }
        }
    });
};

const renderMoviesList = async (version = state.viewVersion) => {
    const snap = await sharedRead('movies', () => getDocs(query(collection(db, 'movies'), limit(50))));
    if (version !== state.viewVersion) return;
    state.movies = snap.docs.map(doc => ({ ...doc.data(), id: doc.id }));
    elements.contentLoader.innerHTML = `
        <div class="toolbar">
            <div class="search-wrapper">
                <ion-icon name="search-outline"></ion-icon>
                <input type="text" id="movie-search" placeholder="Поиск среди первых 50 фильмов..." class="search-input">
            </div>
            <button class="btn-primary" id="add-movie-btn"><ion-icon name="add-circle"></ion-icon> Добавить новый фильм</button>
        </div>
        <div class="table-container glass-container">
            <table class="data-table">
                <thead>
                    <tr>
                        <th>Превью</th>
                        <th>Название и ID</th>
                        <th>Категория</th>
                        <th>Управление</th>
                    </tr>
                </thead>
                <tbody id="movies-tbody"></tbody>
            </table>
        </div>
    `;

    const tbody = document.getElementById('movies-tbody');
    const searchInput = document.getElementById('movie-search');
    
    document.getElementById('add-movie-btn').onclick = () => openMovieEditor();

    const renderMovieRows = (filter = '') => {
        tbody.innerHTML = '';
        const normalizedFilter = normalizeSearch(filter);
        const filtered = state.movies.filter(movie =>
            normalizeSearch(firstText(movie.video_title, movie.title)).includes(normalizedFilter)
        );

        if (filtered.length === 0) {
            tbody.innerHTML = '<tr><td colspan="4" style="text-align:center; padding: 2rem;">Совпадений не найдено.</td></tr>';
            return;
        }

        filtered.forEach(movie => {
            const tr = document.createElement('tr');
            const catObj = findCategory(movie.cat_id);
            const catName = getCategoryName(catObj);
            const thumbSource = firstText(movie.video_thumbnail, movie.thumbnail) || getYoutubeThumbnail(editorSource(movie)) || '/assets/placeholder.png';
            const movieId = escapeHtml(movie.id);
            tr.innerHTML = `
                <td><img src="${escapeHtml(thumbSource)}" style="width: 48px; height: 64px; object-fit: cover; border-radius: 8px; box-shadow: 0 4px 10px rgba(0,0,0,0.3);" onerror="this.onerror=null; this.src='/assets/placeholder.png'"></td>
                <td><div style="font-weight:700; color:white;">${escapeHtml(firstText(movie.video_title, movie.title))}</div><small style="color:var(--text-secondary)">UID: ${movieId}</small></td>
                <td><span class="status-badge" style="background:rgba(255,255,255,0.03); color:rgba(255,255,255,0.7);">${escapeHtml(catName)}</span></td>
                <td>
                    <button class="btn-icon edit-btn" data-id="${movieId}" title="Изменить"><ion-icon name="create"></ion-icon></button>
                    <button class="btn-icon delete-btn" style="color:#ef4444;" data-id="${movieId}" title="Удалить"><ion-icon name="trash"></ion-icon></button>
                </td>
            `;
            tbody.appendChild(tr);
        });

        document.querySelectorAll('.edit-btn').forEach(b => b.onclick = () => openMovieEditor(b.dataset.id));
        document.querySelectorAll('.delete-btn').forEach(b => b.onclick = () => handleDeleteMovie(b.dataset.id));
    };

    searchInput.addEventListener('input', (e) => renderMovieRows(e.target.value));
    renderMovieRows();
};

const renderCategories = () => {
    elements.contentLoader.innerHTML = `
        <div class="toolbar"><button class="btn-primary">+ Создать категорию</button></div>
        <div class="table-container glass-container">
            <table class="data-table">
                <thead><tr><th>Иконка</th><th>ID</th><th>Название</th><th>Опции</th></tr></thead>
                <tbody id="cats-tbody"></tbody>
            </table>
        </div>
    `;
    const tbody = document.getElementById('cats-tbody');
    state.categories.forEach(cat => {
        const tr = document.createElement('tr');
        tr.innerHTML = `
            <td><img src="${escapeHtml(cat.image || cat.category_image)}" style="width: 40px; height: 40px; border-radius: 12px;"></td>
            <td><small>${escapeHtml(categoryKey(cat))}</small></td>
            <td><div style="font-weight:700;">${escapeHtml(getCategoryName(cat))}</div></td>
            <td><button class="btn-icon"><ion-icon name="options"></ion-icon></button></td>
        `;
        tbody.appendChild(tr);
    });
};

const openMovieEditor = async (movieId = null) => {
    const version = ++state.editorVersion;
    state.editingId = movieId;
    elements.modalTitle.innerText = movieId ? 'Редактирование данных' : 'Регистрация нового контента';
    elements.modalFormContent.innerHTML = '<div class="loading-spinner"><div class="spinner"></div></div>';
    elements.modalOverlay.classList.add('active');

    const saveBtn = document.getElementById('save-modal');
    saveBtn.innerText = 'Сохранить изменения';
    saveBtn.disabled = true;
    let movieData = {};
    if (movieId) {
        try {
            const snap = await readFromServer(() => getDoc(doc(db, 'movies', movieId)));
            if (version !== state.editorVersion) return;
            if (!snap.exists()) throw new Error('Фильм не найден.');
            movieData = snap.data();
        } catch (error) {
            if (version !== state.editorVersion) return;
            closeModal();
            alert('Ошибка загрузки фильма: ' + error.message);
            return;
        }
    }

    const catOptions = state.categories.map(c =>
        `<option value="${escapeHtml(categoryKey(c))}">${escapeHtml(getCategoryName(c))}</option>`
    ).join('');

    elements.modalFormContent.innerHTML = `
        <div class="form-group"><label>Название фильма</label><input type="text" id="edit-title" class="search-input" required></div>
        <div class="form-group">
            <label>Жанр / Категория</label>
            <select id="edit-cat" class="search-input" required><option value="">Выберите жанр...</option>${catOptions}</select>
        </div>
        <input type="hidden" id="edit-thumb">
        <div class="form-group"><label>Ссылка на YouTube или прямой поток HTTP(S)</label><input type="url" id="edit-url" class="search-input" required></div>
        <div class="form-group"><label>Описание фильма</label><textarea id="edit-desc" class="search-input"></textarea></div>
    `;

    document.getElementById('edit-title').value = firstText(movieData.video_title, movieData.title);
    document.getElementById('edit-url').value = editorSource(movieData);
    const selected = findCategory(movieData.cat_id);
    document.getElementById('edit-cat').value = selected ? categoryKey(selected) : '';
    document.getElementById('edit-thumb').value = firstText(movieData.video_thumbnail, movieData.thumbnail);
    document.getElementById('edit-desc').value = firstText(movieData.video_description, movieData.description);
    saveBtn.disabled = false;
};

const handleSaveMovie = async (e) => {
    e.preventDefault();
    const saveBtn = document.getElementById('save-modal');
    if (saveBtn.disabled) return;
    const version = state.editorVersion;
    const session = state.reads;
    saveBtn.innerText = 'Сохранение…';
    saveBtn.disabled = true;
    try {
        const title = document.getElementById('edit-title').value.trim();
        if (!title) throw new Error('Укажите название фильма.');
        const source = parseVideoSource(document.getElementById('edit-url').value);
        if (!source) throw new Error('Укажите ссылку на видео YouTube или прямой поток HTTP(S).');
        const category = findCategory(document.getElementById('edit-cat').value);
        if (!category) throw new Error('Выберите категорию.');

        const description = document.getElementById('edit-desc').value;
        const cover = document.getElementById('edit-thumb').value;
        const autoCover = /^https?:\/\/(?:img\.youtube\.com|i\.ytimg\.com)\/vi\//i.test(cover);
        const thumbnail = cover && !autoCover ? cover : getYoutubeThumbnail(source.url);
        const searchTitle = normalizeSearch(title);
        const data = {
            video_title: title, title,
            search_title: searchTitle,
            search_terms: [...new Set(searchTitle.split(' '))],
            video_url: source.url, url: source.url,
            video_type: source.type, type: source.type,
            video_id: source.id,
            video_thumbnail: thumbnail, thumbnail,
            video_description: description, description,
            cat_id: categoryKey(category),
            category_name: getCategoryName(category),
        };
        const editingId = state.editingId;
        if (editingId) await updateDoc(doc(db, 'movies', editingId), data);
        else await addDoc(collection(db, 'movies'), { ...data, date_time: new Date().toISOString() });
        if (session !== state.reads) return;
        invalidateMovies(!editingId);
        if (version === state.editorVersion) closeModal();
        if (state.currentPage === 'movies') await renderPage('movies');
    } catch (error) {
        if (session === state.reads) alert('Ошибка сохранения: ' + error.message);
    } finally {
        if (version === state.editorVersion) {
            saveBtn.innerText = 'Сохранить изменения';
            saveBtn.disabled = false;
        }
    }
};

const handleDeleteMovie = async (id) => {
    const session = state.reads;
    if (!confirm('Permanently wipe this data asset?')) return;
    try {
        await deleteDoc(doc(db, "movies", id));
        if (session !== state.reads) return;
        invalidateMovies();
        if (state.currentPage === 'movies') await renderPage('movies');
    } catch (error) {
        if (session === state.reads) alert('Ошибка удаления: ' + error.message);
    }
};

const renderSettings = async version => {
    const docSnap = await sharedRead('settings', () => getDoc(doc(db, 'settings', 'config')));
    if (version !== state.viewVersion) return;
    const config = docSnap.exists() ? docSnap.data() : {};

    elements.contentLoader.innerHTML = `
            <div class="settings-container glass-container">
                <form id="settings-form">
                    <div class="settings-section">
                        <h3>Основные настройки приложения</h3>
                        <div class="settings-grid">
                            <div class="form-group">
                                <label>Имя пакета (Package Name)</label>
                                <input type="text" id="set-pkg" value="${config.package_name || ''}" class="search-input" placeholder="com.example.app">
                            </div>
                            <div class="form-group">
                                <label>Тип протокола</label>
                                <select id="set-proto" class="search-input">
                                    <option value="HTTPS" ${config.protocol_type === 'HTTPS' ? 'selected' : ''}>HTTPS (рекомендуемый)</option>
                                    <option value="HTTP" ${config.protocol_type === 'HTTP' ? 'selected' : ''}>HTTP</option>
                                </select>
                            </div>
                        </div>
                        <div class="form-group">
                            <label>API Key приложения</label>
                            <input type="text" id="set-app-key" value="${config.app_api_key || ''}" class="search-input" placeholder="Не нужно!">
                        </div>
                    </div>

                    <div class="settings-section">
                        <h3>YouTube</h3>
                        <div class="form-group">
                            <label>YouTube API Key</label>
                            <input type="text" id="set-yt-key" value="${config.youtube_api_key || ''}" class="search-input">
                        </div>
                    </div>

                    <div class="settings-section">
                        <h3>Push-уведомления</h3>
                        <div class="settings-grid">
                            <div class="form-group">
                                <label>Провайдер Push-уведомлений</label>
                                <select id="set-push-prov" class="search-input">
                                    <option value="OneSignal" ${config.push_provider === 'OneSignal' ? 'selected' : ''}>OneSignal</option>
                                    <option value="FCM" ${config.push_provider === 'FCM' ? 'selected' : ''}>FCM (Firebase)</option>
                                </select>
                            </div>
                            <div class="form-group">
                                <label>FCM Тема уведомлений</label>
                                <input type="text" id="set-fcm-topic" value="${config.fcm_topic || ''}" class="search-input">
                            </div>
                        </div>
                        <div class="form-group">
                            <label>FCM Server Key</label>
                            <input type="text" id="set-fcm-key" value="${config.fcm_server_key || ''}" class="search-input">
                        </div>
                        <div class="settings-grid">
                            <div class="form-group">
                                <label>OneSignal App ID</label>
                                <input type="text" id="set-onesignal-id" value="${config.onesignal_app_id || ''}" class="search-input">
                            </div>
                            <div class="form-group">
                                <label>OneSignal REST API Key</label>
                                <input type="text" id="set-onesignal-rest" value="${config.onesignal_rest_key || ''}" class="search-input">
                            </div>
                        </div>
                    </div>

                    <div class="settings-section">
                        <h3>Ads / Yodo1 MAS</h3>
                        <div class="settings-grid">
                            <div class="form-group"><label>All ads enabled</label><select id="set-ads-enabled" class="search-input"><option value="true" ${config.ads?.ads_enabled !== false ? 'selected' : ''}>Enabled</option><option value="false" ${config.ads?.ads_enabled === false ? 'selected' : ''}>Disabled</option></select></div>
                            <div class="form-group"><label>App Open ads</label><select id="set-app-open-enabled" class="search-input"><option value="true" ${config.ads?.app_open_enabled !== false ? 'selected' : ''}>Enabled</option><option value="false" ${config.ads?.app_open_enabled === false ? 'selected' : ''}>Disabled</option></select></div>
                            <div class="form-group"><label>Banner ads</label><select id="set-banner-enabled" class="search-input"><option value="true" ${config.ads?.banner_enabled !== false ? 'selected' : ''}>Enabled</option><option value="false" ${config.ads?.banner_enabled === false ? 'selected' : ''}>Disabled</option></select></div>
                            <div class="form-group"><label>Native ads</label><select id="set-native-enabled" class="search-input"><option value="true" ${config.ads?.native_enabled !== false ? 'selected' : ''}>Enabled</option><option value="false" ${config.ads?.native_enabled === false ? 'selected' : ''}>Disabled</option></select></div>
                            <div class="form-group"><label>Interstitial ads</label><select id="set-interstitial-enabled" class="search-input"><option value="true" ${config.ads?.interstitial_enabled !== false ? 'selected' : ''}>Enabled</option><option value="false" ${config.ads?.interstitial_enabled === false ? 'selected' : ''}>Disabled</option></select></div>
                            <div class="form-group"><label>Interstitial every clicks</label><input type="number" min="1" id="set-interstitial-clicks" value="${config.ads?.interstitial_every_clicks || 3}" class="search-input"></div>
                            <div class="form-group"><label>Interstitial cooldown seconds</label><input type="number" min="30" id="set-interstitial-cooldown" value="${config.ads?.interstitial_min_seconds || 90}" class="search-input"></div>
                            <div class="form-group"><label>Max interstitial per session</label><input type="number" min="1" id="set-interstitial-session-max" value="${config.ads?.max_interstitial_per_session || 4}" class="search-input"></div>
                            <div class="form-group"><label>Home native every sections</label><input type="number" min="1" id="set-native-main-interval" value="${config.ads?.native_main_section_interval || 2}" class="search-input"></div>
                            <div class="form-group"><label>Recommended native index</label><input type="number" min="1" id="set-native-recommended-index" value="${config.ads?.native_recommended_index || 3}" class="search-input"></div>
                            <div class="form-group"><label>App Open cooldown seconds</label><input type="number" min="60" id="set-app-open-cooldown" value="${config.ads?.app_open_min_seconds || 180}" class="search-input"></div>
                        </div>
                    </div>

                    <div class="settings-section">
                        <h3>Политика конфиденциальности</h3>
                        <div class="form-group">
                            <label>Текст политики (HTML поддерживается)</label>
                            <textarea id="set-privacy" class="search-input" style="height: 200px;">${config.privacy_policy || ''}</textarea>
                        </div>
                    </div>

                    <div class="settings-section">
                        <h3>Данные администратора</h3>
                        <div class="settings-grid">
                            <div class="form-group">
                                <label>Логин (Email)</label>
                                <input type="email" id="set-admin-email" value="${state.user ? state.user.email : ''}" class="search-input">
                            </div>
                            <div class="form-group">
                                <label>Новый пароль (оставьте пустым, чтобы не менять)</label>
                                <input type="password" id="set-admin-pass" class="search-input" placeholder="••••••••">
                            </div>
                        </div>
                    </div>

                    <div class="settings-section">
                        <h3>app-ads.txt</h3>
                        <div class="form-group">
                            <label>Содержимое для рекламных сетей (Google, Facebook, etc.)</label>
                            <textarea id="set-app-ads" class="search-input" style="height: 120px; font-family: monospace;">${config.app_ads_txt || ''}</textarea>
                        </div>
                    </div>

                    <div style="display: flex; justify-content: flex-end; margin-top: 2rem;">
                        <button type="submit" class="btn-primary" id="save-settings-btn" style="width: 200px;">Сохранить настройки</button>
                    </div>
                </form>
            </div>
        `;

    document.getElementById('settings-form').onsubmit = handleSaveSettings;
};

const handleSaveSettings = async (e) => {
    e.preventDefault();
    const session = state.reads;
    const btn = document.getElementById('save-settings-btn');
    const passwordEntered = !!document.getElementById('set-admin-pass').value;
    btn.innerText = 'Synchronizing...';
    btn.disabled = true;

    const configData = {
        package_name: document.getElementById('set-pkg').value,
        protocol_type: document.getElementById('set-proto').value,
        app_api_key: document.getElementById('set-app-key').value,
        youtube_api_key: document.getElementById('set-yt-key').value,
        push_provider: document.getElementById('set-push-prov').value,
        fcm_topic: document.getElementById('set-fcm-topic').value,
        fcm_server_key: document.getElementById('set-fcm-key').value,
        onesignal_app_id: document.getElementById('set-onesignal-id').value,
        onesignal_rest_key: document.getElementById('set-onesignal-rest').value,
        ads: {
            ads_enabled: document.getElementById('set-ads-enabled').value === 'true',
            app_open_enabled: document.getElementById('set-app-open-enabled').value === 'true',
            banner_enabled: document.getElementById('set-banner-enabled').value === 'true',
            native_enabled: document.getElementById('set-native-enabled').value === 'true',
            interstitial_enabled: document.getElementById('set-interstitial-enabled').value === 'true',
            interstitial_every_clicks: parseInt(document.getElementById('set-interstitial-clicks').value || '3', 10),
            interstitial_min_seconds: parseInt(document.getElementById('set-interstitial-cooldown').value || '90', 10),
            max_interstitial_per_session: parseInt(document.getElementById('set-interstitial-session-max').value || '4', 10),
            native_main_section_interval: parseInt(document.getElementById('set-native-main-interval').value || '2', 10),
            native_recommended_index: parseInt(document.getElementById('set-native-recommended-index').value || '3', 10),
            app_open_min_seconds: parseInt(document.getElementById('set-app-open-cooldown').value || '180', 10)
        },
        privacy_policy: document.getElementById('set-privacy').value,
        app_ads_txt: document.getElementById('set-app-ads').value
    };

    try {
        // Save config to Firestore (setDoc+merge creates the doc if it doesn't exist)
        await setDoc(doc(db, "settings", "config"), configData, { merge: true });

        if (session !== state.reads) return;
        session.delete('settings');
        if (passwordEntered) {
            alert("Для смены пароля/почты используйте Firebase Console (Безопасность). Прочие настройки сохранены!");
        } else {
            alert("Система успешно синхронизирована!");
        }

    } catch (err) {
        if (session === state.reads) alert("Ошибка сохранения: " + err.message);
    } finally {
        btn.innerText = 'Сохранить настройки';
        btn.disabled = false;
    }
};

const closeModal = () => {
    state.editorVersion++;
    state.editingId = null;
    elements.modalOverlay.classList.remove('active');
};

// --- HELPERS ---
// Android prefers a nonzero cid. Old records may still store the document ID.
const categoryKey = category => {
    const cid = String(category.cid ?? '').trim();
    return cid && cid !== '0' ? cid : String(category.id);
};

const findCategory = id => {
    const key = String(id ?? '').trim();
    return state.categories.find(c => categoryKey(c) === key)
        || state.categories.find(c => String(c.id) === key);
};

const getCategoryName = (cat) => {
    if (!cat) return 'Unknown';
    return cat.category_name || cat.name || cat.title || `ID: ${cat.id}`;
};

const firstText = (...values) =>
    values.find(value => typeof value === 'string' && value.trim()) || '';

const normalizeSearch = title =>
    title.normalize('NFC').toLocaleLowerCase('ru').replace(/ё/g, 'е').trim().replace(/\s+/g, ' ');

const escapeHtml = value => String(value ?? '').replace(/[&<>"']/g, ch => ({
    '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;',
})[ch]);

const isYoutubeId = id => typeof id === 'string' && /^[\w-]{11}$/.test(id);

const editorSource = movie => {
    const raw = [movie.video_url, movie.url].find(value =>
        typeof value === 'string' && value.trim() && value.trim().toLowerCase() !== 'null'
    )?.trim() || '';
    const type = firstText(movie.video_type, movie.type).trim().toLowerCase();
    const id = raw || movie.video_id;
    if ((type === 'youtube' || (!type && !raw)) && isYoutubeId(id)) {
        return 'https://www.youtube.com/watch?v=' + id;
    }
    return raw;
};

// Validate only the source format. Use the raw path and query like Android URI,
// since URL normalizes dot segments and decodes percent-encoded query values.
const parseVideoSource = raw => {
    const url = firstText(raw).trim();
    const parts = /^https?:\/\/([^/?#]+)([^?#]*)/i.exec(url);
    if (!parts || !/^[a-z0-9.\-:\[\]]+$/i.test(parts[1])) return null;
    if (/[\s\\<>"{}|^\x60]|%(?![0-9a-f]{2})/i.test(url)) return null;
    let parsed;
    try {
        parsed = new URL(url);
    } catch {
        return null;
    }
    const host = parsed.hostname;
    if (!host || host.endsWith('.') || parsed.username || parsed.password) return null;
    const path = parts[2];
    let id;
    if (host === 'youtu.be' || host === 'www.youtu.be') {
        id = path.slice(1).replace(/\/$/, '');
    } else if (/^(?:(?:www|m|music)\.)?youtube\.com$/.test(host)) {
        if (path === '/watch') {
            const ids = parsed.search.slice(1).split('&').filter(param => param.startsWith('v='));
            if (ids.length === 1) id = ids[0].slice(2);
        } else {
            id = path.match(/^\/(?:shorts|embed|live|v)\/([\w-]+)\/?$/)?.[1];
        }
    } else if (/^(?:www\.)?youtube-nocookie\.com$/.test(host)) {
        id = path.match(/^\/embed\/([\w-]+)\/?$/)?.[1];
    } else {
        if (/(^|\.)(youtube\.com|youtu\.be|youtube-nocookie\.com)(\.|$)/.test(host)) return null;
        return { url, id: '', type: 'direct' };
    }
    return isYoutubeId(id) ? { url, id, type: 'youtube' } : null;
};

const getYoutubeThumbnail = url => {
    const id = parseVideoSource(url)?.id;
    return id ? 'https://img.youtube.com/vi/' + id + '/hqdefault.jpg' : '';
};

init();
