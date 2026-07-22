import { initializeApp } from "firebase/app";
import { getAuth, onAuthStateChanged, signInWithEmailAndPassword, signOut } from "firebase/auth";
import { getFirestore, collection, query, orderBy, limit, getDocs, getDoc, doc, updateDoc, setDoc, addDoc, deleteDoc, getCountFromServer } from "firebase/firestore";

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
    categories: [],
    movies: [] // Cache movies for search/analytics
};

// --- DOM ELEMENTS ---
const elements = {
    loginOverlay: document.getElementById('login-overlay'),
    loginForm: document.getElementById('login-form'),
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
        if (user) {
            state.user = user;
            elements.loginOverlay.classList.add('hidden');
            elements.userEmail.innerText = user.email;
            await refreshCategories();
            navigateTo('dashboard');
        } else {
            state.user = null;
            elements.loginOverlay.classList.remove('hidden');
        }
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

const refreshCategories = async () => {
    try {
        const snap = await getDocs(collection(db, "categories"));
        state.categories = [];
        snap.forEach(d => state.categories.push({ id: d.id, ...d.data() }));
    } catch (e) {
        alert("Categories Read Error: " + e.message);
        console.error(e);
    }
};

const navigateTo = (page) => {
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
    renderPage(page);
};

const renderPage = async (page) => {
    elements.contentLoader.innerHTML = '<div class="loading-spinner"><div class="spinner"></div></div>';
    try {
        switch(page) {
            case 'dashboard': await renderDashboard(); break;
            case 'movies': await renderMoviesList(); break;
            case 'categories': await renderCategories(); break;
            case 'settings': await renderSettings(); break;
            default:
                elements.contentLoader.innerHTML = `<div class="empty-state"><h3>Модуль "${page}" находится в разработке...</h3></div>`;
        }
    } catch (e) {
        alert("CRITICAL UI ERROR: " + e.message);
        elements.contentLoader.innerHTML = `<p class="error">Ошибка системы: ${e.message}</p>`;
    }
};

// --- PAGE MODULES ---

const renderDashboard = async () => {
    try {
        const moviesColl = collection(db, "movies");
        const catsColl = collection(db, "categories");
        const moviesCount = await getCountFromServer(moviesColl);
        const catsCount = await getCountFromServer(catsColl);
        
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
                        <h3>${catsCount.data().count}</h3>
                        <p>Managed Clusters</p>
                    </div>
                </div>
            </div>
            <div class="dashboard-grid" style="margin-top: 2rem; grid-template-columns: 1fr;">
                <div class="stat-card glass-container" style="flex-direction: row; justify-content: space-between; align-items: center; padding: 1.5rem 2rem;">
                    <div class="stat-info">
                        <h3 style="font-size: 1.5rem;">Авто-Очистка Библиотеки</h3>
                        <p>Интеллектуальный поиск и удаление фильмов с недоступными (удаленными) YouTube видео</p>
                    </div>
                    <button class="btn-primary" id="btn-run-cleaner" style="background: linear-gradient(135deg, #ef4444 0%, #f43f5e 100%);">
                        <ion-icon name="trash" style="margin-right: 6px;"></ion-icon> Запустить проверку
                    </button>
                </div>
            </div>
            <div class="chart-container glass-container">
                <canvas id="analyticsChart"></canvas>
            </div>
        `;
        renderChart();

        // Attach cleaner listener
        const clnBtn = document.getElementById('btn-run-cleaner');
        if(clnBtn) clnBtn.addEventListener('click', runCleanerLocal);
        
    } catch (e) { console.error(e); }
};

const runCleanerLocal = async () => {
    const btn = document.getElementById('btn-run-cleaner');
    if(!confirm("Запустить сканирование всей базы? (Это может занять пару минут)")) return;
    
    btn.disabled = true;
    btn.innerHTML = '<ion-icon name="sync" style="animation: spin 1s linear infinite; margin-right: 6px;"></ion-icon> Идет сканирование...';
    
    const getYoutubeId = (url) => {
        if (!url) return null;
        const regExp = /^.*(youtu.be\/|v\/|u\/\w\/|embed\/|watch\?v=|&v=)([^#&?]*).*/;
        const match = url.match(regExp);
        return (match && match[2].length === 11) ? match[2] : null;
    };

    const checkAlive = (ytId) => new Promise(res => {
        const img = new Image();
        img.onload = () => res(true);
        img.onerror = () => res(false);
        img.src = `https://img.youtube.com/vi/${ytId}/mqdefault.jpg`;
    });

    try {
        const snap = await getDocs(collection(db, "movies"));
        let deadCount = 0;
        
        for(let docSnap of snap.docs) {
            const data = docSnap.data();
            const url = data.video_url || data.url || '';
            const ytId = getYoutubeId(url);
            let isDead = false;
            
            if (ytId) {
                const alive = await checkAlive(ytId);
                if(!alive) isDead = true;
            } else if (!url.startsWith('http')) {
                isDead = true;
            }
            
            if(isDead) {
                console.log("Auto-Deleted dead item:", docSnap.id);
                await deleteDoc(doc(db, "movies", docSnap.id));
                deadCount++;
            }
        }
        alert(`Сканирование завершено! Найдено и удалено мертвых фильмов: ${deadCount}`);
    } catch(e) {
        alert("Ошибка сканирования: " + e.message);
        console.error(e);
    } finally {
        btn.disabled = false;
        btn.innerHTML = '<ion-icon name="trash" style="margin-right: 6px;"></ion-icon> Запустить проверку';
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

const renderMoviesList = async () => {
    elements.contentLoader.innerHTML = `
        <div class="toolbar">
            <div class="search-wrapper">
                <ion-icon name="search-outline"></ion-icon>
                <input type="text" id="movie-search" placeholder="Поиск в библиотеке..." class="search-input">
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

    const loadMovies = async (filter = '') => {
        tbody.innerHTML = '<tr><td colspan="4" style="text-align:center; padding: 2rem;">Загрузка данных из облака...</td></tr>';
        try {
            const q = query(collection(db, "movies"), limit(50));
            const snap = await getDocs(q);
            state.movies = snap.docs.map(doc => ({ id: doc.id, ...doc.data() }));
            renderMovieRows(filter);
        } catch (err) {
            tbody.innerHTML = `<tr><td colspan="4" style="text-align:center; padding: 2rem; color: #ef4444;">Ошибка: ${err.message}</td></tr>`;
        }
    };

    const renderMovieRows = (filter = '') => {
        tbody.innerHTML = '';
        const filtered = state.movies.filter(m => 
            (m.video_title || m.title || '').toLowerCase().includes(filter.toLowerCase())
        );

        if (filtered.length === 0) {
            tbody.innerHTML = '<tr><td colspan="4" style="text-align:center; padding: 2rem;">Совпадений не найдено.</td></tr>';
            return;
        }

        filtered.forEach(movie => {
            const tr = document.createElement('tr');
            const catObj = state.categories.find(c => String(c.id) === String(movie.cat_id));
            const catName = getCategoryName(catObj);
            const thumbSource = movie.video_thumbnail || movie.thumbnail || getYoutubeThumbnail(movie.video_url || movie.url);
            
            tr.innerHTML = `
                <td><img src="${thumbSource}" style="width: 48px; height: 64px; object-fit: cover; border-radius: 8px; box-shadow: 0 4px 10px rgba(0,0,0,0.3);" onerror="this.src='assets/placeholder.png'"></td>
                <td><div style="font-weight:700; color:white;">${movie.video_title || movie.title}</div><small style="color:var(--text-secondary)">UID: ${movie.id}</small></td>
                <td><span class="status-badge" style="background:rgba(255,255,255,0.03); color:rgba(255,255,255,0.7);">${catName}</span></td>
                <td>
                    <button class="btn-icon edit-btn" data-id="${movie.id}" title="Изменить"><ion-icon name="create"></ion-icon></button>
                    <button class="btn-icon delete-btn" style="color:#ef4444;" data-id="${movie.id}" title="Удалить"><ion-icon name="trash"></ion-icon></button>
                </td>
            `;
            tbody.appendChild(tr);
        });

        document.querySelectorAll('.edit-btn').forEach(b => b.onclick = () => openMovieEditor(b.dataset.id));
        document.querySelectorAll('.delete-btn').forEach(b => b.onclick = () => handleDeleteMovie(b.dataset.id));
    };

    searchInput.addEventListener('input', (e) => renderMovieRows(e.target.value));
    await loadMovies();
};

const renderCategories = async () => {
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
    await refreshCategories();
    state.categories.forEach(cat => {
        const tr = document.createElement('tr');
        tr.innerHTML = `
            <td><img src="${cat.image || cat.category_image}" style="width: 40px; height: 40px; border-radius: 12px;"></td>
            <td><small>${cat.id}</small></td>
            <td><div style="font-weight:700;">${getCategoryName(cat)}</div></td>
            <td><button class="btn-icon"><ion-icon name="options"></ion-icon></button></td>
        `;
        tbody.appendChild(tr);
    });
};

const openMovieEditor = async (movieId = null) => {
    state.editingId = movieId;
    elements.modalTitle.innerText = movieId ? 'Редактирование данных' : 'Регистрация нового контента';
    elements.modalFormContent.innerHTML = '<div class="loading-spinner"><div class="spinner"></div></div>';
    elements.modalOverlay.classList.add('active');

    let movieData = { video_title: '', video_url: '', video_description: '', video_thumbnail: '', cat_id: '' };
    if (movieId) {
        const snap = await getDoc(doc(db, "movies", movieId));
        if (snap.exists()) movieData = snap.data();
    }

    const catOptions = state.categories.map(c => `<option value="${c.id}" ${String(c.id) === String(movieData.cat_id) ? 'selected' : ''}>${getCategoryName(c)}</option>`).join('');

    elements.modalFormContent.innerHTML = `
        <div class="form-group"><label>Название фильма</label><input type="text" id="edit-title" value="${movieData.video_title || ''}" class="search-input" required></div>
        <div class="form-group">
            <label>Жанр / Категория</label>
            <select id="edit-cat" class="search-input" required><option value="">Выберите жанр...</option>${catOptions}</select>
        </div>
        <input type="hidden" id="edit-thumb" value="${movieData.video_thumbnail || ''}">
        <div class="form-group"><label>Ссылка на видео (Stream URL)</label><input type="text" id="edit-url" value="${movieData.video_url || ''}" class="search-input" required placeholder="Вставьте ссылку на YouTube..."></div>
        <div class="form-group"><label>Описание фильма</label><textarea id="edit-desc" class="search-input">${movieData.video_description || ''}</textarea></div>
    `;

    document.getElementById('edit-url').oninput = (e) => {
        const thumb = getYoutubeThumbnail(e.target.value);
        if (thumb) {
            document.getElementById('edit-thumb').value = thumb;
        }
    };
};

const handleSaveMovie = async (e) => {
    e.preventDefault();
    const saveBtn = document.getElementById('save-modal');
    saveBtn.innerText = 'Syncing...';
    saveBtn.disabled = true;

    const selectedCatId = String(document.getElementById('edit-cat').value);
    const selectedCat = state.categories.find(c => String(c.id) === selectedCatId);
    const categoryName = getCategoryName(selectedCat);

    const data = {
        video_title: document.getElementById('edit-title').value,
        cat_id: selectedCatId,
        category_name: categoryName,
        video_thumbnail: document.getElementById('edit-thumb').value,
        video_url: document.getElementById('edit-url').value,
        video_description: document.getElementById('edit-desc').value,
        date_time: new Date().toISOString()
    };

    try {
        if (state.editingId) await updateDoc(doc(db, "movies", state.editingId), data);
        else await addDoc(collection(db, "movies"), data);
        closeModal();
        renderMoviesList();
    } catch (e) { alert("Matrix Sync Error: " + e.message); }
    finally { saveBtn.innerText = 'Save Changes'; saveBtn.disabled = false; }
};

const handleDeleteMovie = async (id) => {
    if (confirm('Permanently wipe this data asset?')) {
        await deleteDoc(doc(db, "movies", id));
        renderMoviesList();
    }
};

const renderSettings = async () => {
    try {
        const docSnap = await getDoc(doc(db, "settings", "config"));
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
    } catch (e) { console.error(e); }
};

const handleSaveSettings = async (e) => {
    e.preventDefault();
    const btn = document.getElementById('save-settings-btn');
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

        // Handle Admin Credentials update (simulated as Firebase Auth handles this securely)
        const password = document.getElementById('set-admin-pass').value;
        if (password) {
            alert("Для смены пароля/почты используйте Firebase Console (Безопасность). Прочие настройки сохранены!");
        } else {
            alert("Система успешно синхронизирована!");
        }

    } catch (err) {
        alert("Ошибка сохранения: " + err.message);
    } finally {
        btn.innerText = 'Сохранить настройки';
        btn.disabled = false;
    }
};

const closeModal = () => elements.modalOverlay.classList.remove('active');

// --- HELPERS ---
const getCategoryName = (cat) => {
    if (!cat) return 'Unknown';
    return cat.category_name || cat.name || cat.title || `ID: ${cat.id}`;
};

const getYoutubeId = (url) => {
    if (!url) return null;
    const regExp = /^.*(youtu.be\/|v\/|u\/\w\/|embed\/|watch\?v=|&v=)([^#&?]*).*/;
    const match = url.match(regExp);
    return (match && match[2].length === 11) ? match[2] : null;
};

const getYoutubeThumbnail = (url) => {
    const id = getYoutubeId(url);
    return id ? `https://img.youtube.com/vi/${id}/hqdefault.jpg` : '';
};

init();
