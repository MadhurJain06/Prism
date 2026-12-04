import { useState } from 'react'
import {
  ArrowDownRight,
  ArrowUpRight,
  BarChart3,
  Bell,
  ChevronDown,
  CircleDollarSign,
  ClipboardList,
  LayoutDashboard,
  Menu,
  Plus,
  Search,
  Tag,
  TicketCheck,
} from 'lucide-react'

const navigation = [
  { label: 'Dashboard', icon: LayoutDashboard },
  { label: 'Promotions', icon: Tag },
  { label: 'Pricing Simulator', icon: CircleDollarSign },
  { label: 'Quotes', icon: ClipboardList },
  { label: 'Redemptions', icon: TicketCheck },
]

const metrics = [
  { label: 'Active promotions', value: '24', change: '+12.5%', up: true, icon: Tag },
  { label: 'Revenue influenced', value: '$84,290', change: '+8.2%', up: true, icon: CircleDollarSign },
  { label: 'Redemption rate', value: '18.6%', change: '-2.4%', up: false, icon: TicketCheck },
  { label: 'Pending quotes', value: '12', change: '+3 this week', up: true, icon: ClipboardList },
]

const activity = [
  { name: 'Summer Bundle — 15% off', type: 'Promotion created', status: 'Active', time: '12 min ago', initials: 'SB', tone: 'blue' },
  { name: 'Enterprise Annual Plan', type: 'Quote requested', status: 'Pending', time: '48 min ago', initials: 'EA', tone: 'violet' },
  { name: 'New customer welcome', type: 'Promotion updated', status: 'Active', time: '2 hours ago', initials: 'NW', tone: 'green' },
  { name: 'Q3 volume pricing', type: 'Price simulated', status: 'Draft', time: '3 hours ago', initials: 'QV', tone: 'amber' },
]

function App() {
  const [activePage, setActivePage] = useState('Dashboard')
  const [menuOpen, setMenuOpen] = useState(false)

  return (
    <div className="app-shell">
      <aside className={`sidebar ${menuOpen ? 'sidebar-open' : ''}`}>
        <a className="brand" href="#dashboard" onClick={() => setActivePage('Dashboard')}>
          <span className="brand-mark">P</span>
          <span className="brand-name">prism<span>.</span></span>
        </a>
        <div className="workspace-label">WORKSPACE</div>
        <button className="workspace-picker">
          <span className="workspace-avatar">A</span>
          <span className="workspace-copy"><strong>Acme Inc.</strong><small>Growth team</small></span>
          <ChevronDown size={16} />
        </button>
        <div className="nav-label">MENU</div>
        <nav className="main-nav" aria-label="Main navigation">
          {navigation.map(({ label, icon: Icon }) => (
            <button
              className={`nav-item ${activePage === label ? 'nav-item-active' : ''}`}
              key={label}
              onClick={() => { setActivePage(label); setMenuOpen(false) }}
            >
              <Icon size={18} strokeWidth={1.8} />
              <span>{label}</span>
              {label === 'Quotes' && <span className="nav-count">4</span>}
            </button>
          ))}
        </nav>
        <div className="sidebar-bottom">
          <div className="help-card">
            <div className="help-icon"><BarChart3 size={17} /></div>
            <strong>Need a hand?</strong>
            <p>Visit the resource center to get started.</p>
            <button>Explore resources <ArrowUpRight size={14} /></button>
          </div>
          <button className="profile-button">
            <span className="profile-avatar">JD</span>
            <span className="profile-copy"><strong>Jordan Davis</strong><small>Admin</small></span>
            <ChevronDown size={16} />
          </button>
        </div>
      </aside>

      <main className="main-area">
        <header className="topbar">
          <button className="mobile-menu icon-button" aria-label="Toggle navigation" onClick={() => setMenuOpen(!menuOpen)}><Menu size={20} /></button>
          <div className="breadcrumb"><span>Workspace</span><span className="breadcrumb-divider">/</span><strong>{activePage}</strong></div>
          <div className="topbar-actions">
            <button className="search-box" aria-label="Search"><Search size={17} /><span>Search anything...</span><kbd>⌘ K</kbd></button>
            <button className="icon-button notification-button" aria-label="Notifications"><Bell size={18} /><i /></button>
            <span className="topbar-avatar">JD</span>
          </div>
        </header>

        <div className="page-content">
          <section className="page-heading">
            <div><div className="eyebrow">MONDAY, JUNE 16, 2025</div><h1>Good morning, Jordan <span>✦</span></h1><p>Here's what's happening with your promotions today.</p></div>
            <button className="primary-button"><Plus size={17} /> Create promotion</button>
          </section>

          <section className="metrics-grid" aria-label="Performance overview">
            {metrics.map(({ label, value, change, up, icon: Icon }) => (
              <article className="metric-card" key={label}>
                <div className="metric-top"><span>{label}</span><span className="metric-icon"><Icon size={17} /></span></div>
                <div className="metric-value">{value}</div>
                <div className={`metric-change ${up ? 'positive' : 'negative'}`}>
                  {up ? <ArrowUpRight size={14} /> : <ArrowDownRight size={14} />}
                  <strong>{change}</strong><span>{label === 'Pending quotes' ? '' : 'vs. last month'}</span>
                </div>
              </article>
            ))}
          </section>

          <section className="content-grid">
            <article className="panel performance-panel">
              <div className="panel-heading"><div><h2>Performance overview</h2><p>Track how your promotions are performing</p></div><button className="select-button">Last 30 days <ChevronDown size={15} /></button></div>
              <div className="chart-summary"><strong>$42,580</strong><span className="chart-growth"><ArrowUpRight size={14} /> 12.8%</span><small>vs. previous 30 days</small></div>
              <div className="chart-area" aria-label="Revenue chart showing a generally increasing trend">
                <div className="chart-y-labels"><span>$50k</span><span>$40k</span><span>$30k</span><span>$20k</span><span>$10k</span></div>
                <div className="chart-plot">
                  <div className="chart-gridline" /><div className="chart-gridline" /><div className="chart-gridline" /><div className="chart-gridline" /><div className="chart-gridline" />
                  <svg viewBox="0 0 700 190" preserveAspectRatio="none" role="img" aria-label="Revenue increased from 18 thousand to 42 thousand dollars">
                    <defs><linearGradient id="fill" x1="0" x2="0" y1="0" y2="1"><stop offset="0%" stopColor="#3978e8" stopOpacity=".16" /><stop offset="100%" stopColor="#3978e8" stopOpacity="0" /></linearGradient></defs>
                    <path d="M0 148 C35 143 45 132 70 137 S115 126 140 130 S185 111 210 119 S255 100 280 106 S325 82 350 95 S395 78 420 82 S465 62 490 73 S535 52 560 59 S605 43 630 48 S675 24 700 30 V190 H0Z" fill="url(#fill)" />
                    <path d="M0 148 C35 143 45 132 70 137 S115 126 140 130 S185 111 210 119 S255 100 280 106 S325 82 350 95 S395 78 420 82 S465 62 490 73 S535 52 560 59 S605 43 630 48 S675 24 700 30" fill="none" stroke="#3978e8" strokeWidth="3" vectorEffect="non-scaling-stroke" />
                  </svg>
                  <div className="chart-x-labels"><span>May 18</span><span>May 23</span><span>May 28</span><span>Jun 02</span><span>Jun 07</span><span>Jun 12</span><span>Jun 16</span></div>
                </div>
              </div>
            </article>

            <article className="panel promotions-panel">
              <div className="panel-heading"><div><h2>Top promotions</h2><p>By revenue generated</p></div><button className="text-button">View all <ArrowUpRight size={14} /></button></div>
              <div className="promotion-list">
                <div className="promotion-row"><span className="promotion-rank">01</span><span className="promotion-details"><strong>Summer bundle deal</strong><small>Percentage discount</small></span><span className="promotion-revenue">$18,420</span></div>
                <div className="promotion-row"><span className="promotion-rank">02</span><span className="promotion-details"><strong>Welcome offer</strong><small>First order discount</small></span><span className="promotion-revenue">$12,850</span></div>
                <div className="promotion-row"><span className="promotion-rank">03</span><span className="promotion-details"><strong>Volume pricing Q2</strong><small>Tiered pricing</small></span><span className="promotion-revenue">$8,640</span></div>
                <div className="promotion-row"><span className="promotion-rank">04</span><span className="promotion-details"><strong>Loyalty rewards</strong><small>Fixed amount</small></span><span className="promotion-revenue">$6,210</span></div>
              </div>
            </article>
          </section>

          <section className="panel activity-panel">
            <div className="panel-heading"><div><h2>Recent activity</h2><p>A snapshot of what your team has been up to</p></div><button className="text-button">View activity <ArrowUpRight size={14} /></button></div>
            <div className="activity-table-wrap"><table><thead><tr><th>NAME</th><th>TYPE</th><th>STATUS</th><th>LAST UPDATED</th><th /></tr></thead><tbody>{activity.map((item) => <tr key={item.name}><td><span className={`activity-avatar ${item.tone}`}>{item.initials}</span><strong>{item.name}</strong></td><td>{item.type}</td><td><span className={`status status-${item.status.toLowerCase()}`}><i />{item.status}</span></td><td>{item.time}</td><td><button className="row-more" aria-label={`More options for ${item.name}`}>···</button></td></tr>)}</tbody></table></div>
          </section>
          <footer className="page-footer"><span>© 2025 Prism. All rights reserved.</span><span><a href="#help">Help center</a><a href="#privacy">Privacy</a><a href="#terms">Terms</a></span></footer>
        </div>
      </main>
    </div>
  )
}

export default App
