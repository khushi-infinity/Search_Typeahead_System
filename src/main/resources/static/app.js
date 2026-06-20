document.addEventListener('DOMContentLoaded', () => {
    // --- UI Elements ---
    const searchInput = document.getElementById('search-input');
    const clearBtn = document.getElementById('clear-btn');
    const searchSubmitBtn = document.getElementById('search-submit-btn');
    const suggestionsDropdown = document.getElementById('suggestions-dropdown');
    const suggestionsList = document.getElementById('suggestions-list');
    const responseOutput = document.getElementById('response-output');
    const trendingList = document.getElementById('trending-list');
    const rankingModeToggle = document.getElementById('ranking-mode-toggle');
    const clearCacheBtn = document.getElementById('clear-cache-btn');

    // --- Toggle Labels ---
    const basicLabel = document.querySelector('.basic-label');
    const trendingLabel = document.querySelector('.trending-label');

    // --- Cache Debug Elements ---
    const debugPrefix = document.getElementById('debug-prefix');
    const debugHash = document.getElementById('debug-hash');
    const debugNode = document.getElementById('debug-node');
    const debugState = document.getElementById('debug-state');

    // --- Stats Elements ---
    const statLatencyAvg = document.getElementById('stat-latency-avg');
    const statLatencyP95 = document.getElementById('stat-latency-p95');
    const statCacheHitRate = document.getElementById('stat-cache-hit-rate');
    const statDbReads = document.getElementById('stat-db-reads');
    const statDbWrites = document.getElementById('stat-writes-db');
    const statSearchesLogical = document.getElementById('stat-searches-logical');
    const statBatchSavings = document.getElementById('stat-batch-savings');
    const statReductionBarFill = document.getElementById('stat-reduction-bar-fill');
    const statReductionBarLabel = document.getElementById('stat-reduction-bar-label');

    // --- Active State variables ---
    let currentSuggestions = [];
    let selectedIndex = -1;
    let isTrendingMode = false;

    // --- Initialize UI State ---
    updateToggleLabels();
    fetchMetrics();
    fetchTrending();

    // Poll metrics and trending list every 1.5 seconds
    setInterval(fetchMetrics, 1500);
    setInterval(fetchTrending, 2500);

    // --- Event Listeners ---
    searchInput.addEventListener('input', debounce(handleSearchInput, 200));
    
    searchInput.addEventListener('keydown', handleKeyboardNavigation);

    clearBtn.addEventListener('click', () => {
        searchInput.value = '';
        clearBtn.style.display = 'none';
        closeDropdown();
        clearCacheDebugUI();
        searchInput.focus();
    });

    searchSubmitBtn.addEventListener('click', () => {
        submitSearch(searchInput.value);
    });

    rankingModeToggle.addEventListener('change', (e) => {
        isTrendingMode = e.target.checked;
        updateToggleLabels();
        // Immediately refresh suggestions with the new mode
        if (searchInput.value.trim().length > 0) {
            fetchSuggestions(searchInput.value.trim());
        }
    });

    clearCacheBtn.addEventListener('click', async () => {
        try {
            const res = await fetch('/metrics/clear-cache', { method: 'POST' });
            const data = await res.json();
            showResponse(`System: ${data.message}`, true);
            fetchMetrics();
        } catch (err) {
            console.error('Error clearing cache:', err);
        }
    });

    // Close dropdown when clicking outside
    document.addEventListener('click', (e) => {
        if (!e.target.closest('.search-container')) {
            closeDropdown();
        }
    });

    // --- Search Autocomplete Logic ---

    function handleSearchInput() {
        const query = searchInput.value.trim();
        if (query.length > 0) {
            clearBtn.style.display = 'flex';
            fetchSuggestions(query);
            fetchCacheDebug(query);
        } else {
            clearBtn.style.display = 'none';
            closeDropdown();
            clearCacheDebugUI();
        }
    }

    async function fetchSuggestions(prefix) {
        try {
            const url = `/suggest?q=${encodeURIComponent(prefix)}&trending=${isTrendingMode}`;
            const startTime = performance.now();
            const res = await fetch(url);
            const data = await res.json();
            
            currentSuggestions = data;
            selectedIndex = -1;
            renderSuggestions(data);
        } catch (err) {
            console.error('Error fetching suggestions:', err);
        }
    }

    function renderSuggestions(suggestions) {
        suggestionsList.innerHTML = '';
        
        if (suggestions.length === 0) {
            const li = document.createElement('li');
            li.className = 'suggestion-item empty-trend';
            li.style.cursor = 'default';
            li.innerHTML = `<span class="suggestion-text"><i class="fa-solid fa-face-frown"></i> No matches found</span>`;
            suggestionsList.appendChild(li);
            openDropdown();
            return;
        }

        suggestions.forEach((item, index) => {
            const li = document.createElement('li');
            li.className = 'suggestion-item';
            li.dataset.index = index;

            const isHit = item.cacheNode && item.cacheNode.includes('HIT');
            const cleanNodeName = item.cacheNode ? item.cacheNode.replace(' (HIT)', '').replace(' (MISS)', '') : 'N/A';

            li.innerHTML = `
                <span class="suggestion-text">
                    <i class="fa-solid fa-clock-rotate-left"></i>
                    ${highlightPrefix(item.query, searchInput.value.trim())}
                </span>
                <div class="suggestion-meta">
                    <span class="suggestion-count">${formatNumber(item.count)} searches</span>
                    <span class="suggestion-node ${isHit ? 'hit' : ''}">${cleanNodeName}</span>
                </div>
            `;

            li.addEventListener('click', () => {
                searchInput.value = item.query;
                submitSearch(item.query);
            });

            suggestionsList.appendChild(li);
        });

        openDropdown();
    }

    function highlightPrefix(text, prefix) {
        if (!prefix) return text;
        const normalizedText = text.toLowerCase();
        const normalizedPrefix = prefix.toLowerCase();
        
        if (normalizedText.startsWith(normalizedPrefix)) {
            const len = prefix.length;
            return `<strong>${text.substring(0, len)}</strong>${text.substring(len)}`;
        }
        return text;
    }

    function openDropdown() {
        suggestionsDropdown.style.display = 'block';
    }

    function closeDropdown() {
        suggestionsDropdown.style.display = 'none';
        selectedIndex = -1;
    }

    // --- Keyboard Navigation ---

    function handleKeyboardNavigation(e) {
        const items = suggestionsList.querySelectorAll('.suggestion-item');
        if (suggestionsDropdown.style.display === 'none' || items.length === 0) {
            if (e.key === 'Enter') {
                submitSearch(searchInput.value);
            }
            return;
        }

        if (e.key === 'ArrowDown') {
            e.preventDefault();
            selectedIndex = (selectedIndex + 1) % items.length;
            updateSelectedSuggestion(items);
        } else if (e.key === 'ArrowUp') {
            e.preventDefault();
            selectedIndex = (selectedIndex - 1 + items.length) % items.length;
            updateSelectedSuggestion(items);
        } else if (e.key === 'Enter') {
            e.preventDefault();
            if (selectedIndex >= 0 && selectedIndex < currentSuggestions.length) {
                const selectedQuery = currentSuggestions[selectedIndex].query;
                searchInput.value = selectedQuery;
                submitSearch(selectedQuery);
            } else {
                submitSearch(searchInput.value);
            }
        } else if (e.key === 'Escape') {
            closeDropdown();
        }
    }

    function updateSelectedSuggestion(items) {
        items.forEach((item, index) => {
            if (index === selectedIndex) {
                item.classList.add('selected');
                searchInput.value = currentSuggestions[index].query;
                fetchCacheDebug(currentSuggestions[index].query);
                item.scrollIntoView({ block: 'nearest' });
            } else {
                item.classList.remove('selected');
            }
        });
    }

    // --- Search Submission ---

    async function submitSearch(query) {
        if (!query || query.trim().length === 0) return;
        closeDropdown();

        try {
            showResponse(`Sending request...`, false);
            
            const res = await fetch('/search', {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify({ query: query.trim() })
            });
            const data = await res.json();
            
            showResponse(JSON.stringify(data, null, 2), false);
            
            // Instantly trigger metrics update
            setTimeout(fetchMetrics, 300);
            setTimeout(fetchTrending, 300);
        } catch (err) {
            console.error('Error submitting search:', err);
            showResponse(`Error: ${err.message}`, true);
        }
    }

    function showResponse(text, isError) {
        responseOutput.classList.remove('placeholder');
        if (isError) {
            responseOutput.style.color = 'var(--danger-red)';
            responseOutput.innerHTML = `<i class="fa-solid fa-triangle-exclamation"></i> ${text}`;
        } else {
            responseOutput.style.color = 'var(--success-green)';
            responseOutput.innerHTML = `<i class="fa-solid fa-check-circle"></i> ${text}`;
        }
    }

    // --- Cache Debug API Call ---

    async function fetchCacheDebug(prefix) {
        try {
            const res = await fetch(`/cache/debug?prefix=${encodeURIComponent(prefix)}`);
            const data = await res.json();
            
            // Basic route mode debug info
            const debugMode = isTrendingMode ? data.trending : data.basic;
            
            debugPrefix.textContent = `"${data.prefix}"`;
            debugHash.textContent = formatHash32(debugMode.hash);
            debugNode.textContent = debugMode.nodeId;
            
            const stateSpan = document.createElement('span');
            stateSpan.className = debugMode.cached ? 'text-green bold' : 'text-orange bold';
            stateSpan.innerHTML = debugMode.cached ? 
                `<i class="fa-solid fa-circle-check"></i> HIT (Cached)` : 
                `<i class="fa-solid fa-circle-xmark"></i> MISS (Direct lookup)`;
            
            debugState.innerHTML = '';
            debugState.appendChild(stateSpan);

            // Highlight target node dot in visualization
            highlightActiveNodeDot(debugMode.nodeId);
        } catch (err) {
            console.error('Error getting cache debug:', err);
        }
    }

    function clearCacheDebugUI() {
        debugPrefix.textContent = '-';
        debugHash.textContent = '-';
        debugNode.textContent = '-';
        debugState.textContent = '-';
        highlightActiveNodeDot(null);
    }

    function highlightActiveNodeDot(activeNodeId) {
        for (let i = 1; i <= 4; i++) {
            const nodeId = `CacheNode-${i}`;
            const dotElement = document.getElementById(`dot-node${i}`);
            if (dotElement) {
                if (nodeId === activeNodeId) {
                    dotElement.classList.add('active');
                } else {
                    dotElement.classList.remove('active');
                }
            }
        }
    }

    // --- Metrics & Dashboard Updating ---

    async function fetchMetrics() {
        try {
            const res = await fetch('/metrics');
            const data = await res.json();
            
            // Latencies
            statLatencyAvg.textContent = `${data.avgLatencyMs.toFixed(2)} ms`;
            statLatencyP95.textContent = `${data.p95LatencyMs.toFixed(2)} ms`;
            
            // Cache Hit Rate
            statCacheHitRate.textContent = `${(data.cacheHitRate * 100).toFixed(1)}%`;
            
            // Database counters
            statDbReads.textContent = formatNumber(data.dbReads);
            statDbWrites.textContent = formatNumber(data.dbWrites);
            statSearchesLogical.textContent = formatNumber(data.logicalSearches);
            
            // Write savings
            const savingsPercent = (data.batchWriteSavings * 100).toFixed(0);
            statBatchSavings.textContent = `${savingsPercent}%`;
            statReductionBarFill.style.width = `${savingsPercent}%`;
            statReductionBarLabel.textContent = `${savingsPercent}% savings`;

            // Individual node sizes
            if (data.cacheNodeSizes) {
                for (let i = 1; i <= 4; i++) {
                    const nodeId = `CacheNode-${i}`;
                    const sizeEl = document.getElementById(`size-node${i}`);
                    if (sizeEl) {
                        const size = data.cacheNodeSizes[nodeId] || 0;
                        sizeEl.textContent = `${size} key${size === 1 ? '' : 's'}`;
                    }
                }
            }
        } catch (err) {
            console.error('Error fetching metrics:', err);
        }
    }

    async function fetchTrending() {
        try {
            const res = await fetch('/trending');
            const data = await res.json();
            
            trendingList.innerHTML = '';
            
            if (data.length === 0) {
                trendingList.innerHTML = `<li class="empty-trend">No recent searches recorded yet. Try submitting searches!</li>`;
                return;
            }

            data.forEach(item => {
                const cleanQuery = item.split(' (')[0];
                const countPart = item.substring(item.indexOf(' (') + 1).replace(')', '');
                
                const li = document.createElement('li');
                li.className = 'trending-chip';
                li.innerHTML = `<i class="fa-solid fa-arrow-trend-up"></i> ${cleanQuery} <span style="font-size:0.7rem; opacity:0.7">(${countPart})</span>`;
                
                li.addEventListener('click', () => {
                    searchInput.value = cleanQuery;
                    clearBtn.style.display = 'flex';
                    searchInput.focus();
                    handleSearchInput();
                });
                
                trendingList.appendChild(li);
            });
        } catch (err) {
            console.error('Error fetching trending list:', err);
        }
    }

    // --- Helper Formatting Utils ---

    function formatNumber(num) {
        return num.toLocaleString();
    }

    function formatHash32(hash) {
        if (hash === null || hash === undefined) return '-';
        // Display unsigned 32-bit hex representation
        const unsignedHash = hash >>> 0;
        return '0x' + unsignedHash.toString(16).toUpperCase().padStart(8, '0');
    }

    function updateToggleLabels() {
        if (isTrendingMode) {
            basicLabel.classList.remove('active');
            trendingLabel.classList.add('active');
        } else {
            basicLabel.classList.add('active');
            trendingLabel.classList.remove('active');
        }
    }

    // Debouncing utility
    function debounce(func, delay) {
        let timer;
        return function (...args) {
            clearTimeout(timer);
            timer = setTimeout(() => func.apply(this, args), delay);
        };
    }
});
