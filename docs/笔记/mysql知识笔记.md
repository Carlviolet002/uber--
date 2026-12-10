# MySQL 四种隔离级别具体是如何实现的

> 面试高频考点。核心结论先说在前面：**隔离级别不是一个开关，而是「MVCC（多版本并发控制）+ 各种锁」按不同策略组合出来的结果**。
> 快照读（普通 SELECT）靠 MVCC 的 ReadView 实现；当前读（SELECT ... FOR UPDATE / UPDATE / DELETE / INSERT）靠锁实现。

---

## 一、先建立问题背景

### 1.1 并发事务不隔离会引发什么问题

| 问题 | 定义 | 关注点 |
|---|---|---|
| 脏读（Dirty Read） | 读到了其他事务**未提交**的数据，一旦对方回滚，读到的就是脏数据 | 读未提交 |
| 不可重复读（Non-repeatable Read） | 同一事务内两次读同一行，结果**不同** | 针对 UPDATE / DELETE，重点是**已提交的修改** |
| 幻读（Phantom Read） | 同一事务内两次范围查询，结果集**行数不同** | 针对 INSERT，重点是**新插入的行** |

### 1.2 SQL92 定义的四种隔离级别

隔离程度由低到高：

| 隔离级别 | 脏读 | 不可重复读 | 幻读 |
|---|---|---|---|
| 读未提交 READ UNCOMMITTED | 可能 | 可能 | 可能 |
| 读已提交 READ COMMITTED | 不可能 | 可能 | 可能 |
| 可重复读 REPEATABLE READ | 不可能 | 不可能 | 可能（InnoDB 基本解决） |
| 串行化 SERIALIZABLE | 不可能 | 不可能 | 不可能 |

> ⚠️ MySQL InnoDB 的 **RR 比标准定义的 RR 更强**——借助 Next-Key Lock，幻读也基本被解决。

---

## 二、实现隔离级别的两大基石

### 2.1 基石一：MVCC 三件套

MVCC 只在 InnoDB 下生效，依赖三个东西：**隐藏列 + undo log 版本链 + ReadView**。

#### （1）隐藏列

每行记录除了你定义的业务列，InnoDB 还会自动维护：

| 隐藏列 | 大小 | 作用 |
|---|---|---|
| `DB_TRX_ID` | 6 字节 | 最后一次修改该行的**事务 ID** |
| `DB_ROLL_PTR` | 7 字节 | **回滚指针**，指向 undo log 中的上一个版本 |
| `DB_ROW_ID` | 6 字节 | 隐藏主键（表没有显式主键时才生成） |

#### （2）undo log 版本链

每次 UPDATE 一行， InnoDB 不会直接覆盖，而是：
1. 把旧版本写进 undo log；
2. 新版本的 `DB_ROLL_PTR` 指向这条 undo log；
3. 于是同一行的多个版本被串成一条**版本链**。

```
        链头（最新版本）                链尾（最老版本）
  +----------------+      +----------------+      +----------------+
  | 行记录 trx=30  | ---> | undo trx=20    | ---> | undo trx=10    |
  | ROLL_PTR ------|      | ROLL_PTR ------|      | ROLL_PTR = NULL|
  +----------------+      +----------------+      +----------------+
```

MVCC 并不真的复制整行数据，而是靠回滚指针把历史版本"链"起来。

#### （3）ReadView（一致性视图）

ReadView 是事务做**快照读**时生成的"读视图"，决定当前事务能看到版本链上哪个版本。它有四个核心字段：

| 字段 | 含义 |
|---|---|
| `m_ids` | 生成 ReadView 时，当前**活跃（未提交）**的事务 ID 集合 |
| `min_trx_id` | `m_ids` 中的最小值 |
| `max_trx_id` | 生成 ReadView 时，系统**即将分配的下一个**事务 ID（注意：不是 m_ids 的最大值） |
| `creator_trx_id` | 创建这个 ReadView 的事务自己的 ID |

#### （4）可见性判断算法（面试必背）

对版本链上某个版本的 `DB_TRX_ID = trx_id`，从上到下判断：

```
1. trx_id == creator_trx_id        → 可见（自己改的，自己当然能看）
2. trx_id <  min_trx_id            → 可见（生成视图前就已提交）
3. trx_id >= max_trx_id            → 不可见（视图生成之后才开启的事务）
4. min_trx_id <= trx_id < max_trx_id:
       trx_id 在 m_ids 中          → 不可见（生成视图时还没提交）
       trx_id 不在 m_ids 中        → 可见（生成视图时已经提交）
```

沿版本链从头到尾找，遇到第一个"可见"的版本就是读到的结果。全不可见则返回空。

**一句话记忆：读自己改的、读视图生成前已提交的；不读视图生成时还活着的、不读视图生成后才开启的。**

### 2.2 基石二：锁机制

#### 两种读

| 读类型 | 例子 | 走不走 MVCC | 加不加锁 |
|---|---|---|---|
| 快照读（一致性非锁定读） | 普通 `SELECT *` | 走，读 ReadView 判定的历史版本 | 不加锁 |
| 当前读（锁定读） | `SELECT ... FOR UPDATE`、`LOCK IN SHARE MODE`、`UPDATE/DELETE/INSERT` | 不走，读**最新**版本 | 加锁 |

> 💡 **关键认知**：隔离级别的 MVCC 部分只影响快照读；当前读一律靠锁实现。

#### 锁的粒度

- **Record Lock（记录锁）**：锁单条索引记录。
- **Gap Lock（间隙锁）**：锁索引记录之间的间隙，不含记录本身，纯"区间"。
- **Next-Key Lock（临键锁）**：Record Lock + Gap Lock，锁一个**左开右闭**的区间 —— InnoDB 默认的行锁算法，正是它让 RR 解决了幻读。
- **意向锁**：IS / IX，表级锁，用于快速判断表里是否有行锁，避免逐行扫描。

---

## 三、四种隔离级别的实现（核心）

### 3.1 READ UNCOMMITTED（读未提交）

**实现：**
- 快照读：**不使用 ReadView**，直接读版本链最新版本 → 能读到别的事务未提交的数据 → **脏读**。
- 当前读：加 Record Lock（X 锁），但**不加 Gap Lock**。

这是最"偷懒"的实现，几乎没有隔离性，生产环境不用。

### 3.2 READ COMMITTED（读已提交）

**实现：**
- 快照读：**每条 SELECT 语句都重新生成一个 ReadView**（语句级视图）。因为同一事务内两次 SELECT 用的是不同视图，事务 B 在两次之间提交的修改对第二次 SELECT 可见 → **不可重复读**。
- 当前读：加 Record Lock；**RC 下 Gap Lock 基本被禁用**（除外键约束、duplicate key 检查等特殊情况），因此存在**幻读**。

> 例子：事务 A 第一次 SELECT 读到余额 100；事务 B 把余额改成 200 并提交；事务 A 第二次 SELECT 生成新视图，读到 200 —— 同一事务两次读不同。

### 3.3 REPEATABLE READ（可重复读，InnoDB 默认）

**实现：**
- 快照读：**事务内第一次快照读时生成 ReadView，之后整个事务复用同一个视图**（事务级视图）。所以同一事务内多次读结果一致 → **解决不可重复读**。
- 当前读：使用 **Next-Key Lock（记录锁 + 间隙锁）**，锁住索引记录和间隙，阻止其他事务在该范围内插入新行 → **基本解决幻读**。

**为什么说"基本解决"而不是"完全解决"？**
如果事务先用快照读看到旧视图，紧接着用当前读（`SELECT ... FOR UPDATE`）却读到了别的事务新插入的行，会出现"快照读与当前读结果不一致"的诡异现象。要彻底避免，事务一开始就用一致性锁定读，例如：
```sql
START TRANSACTION WITH CONSISTENT SNAPSHOT;
SELECT * FROM t WHERE id > 100 FOR UPDATE;  -- 当前读，直接加 Next-Key Lock
```

> RR 是 InnoDB 默认隔离级别，兼顾性能与一致性，因为 Next-Key Lock 的额外开销可接受。

### 3.4 SERIALIZABLE（串行化）

**实现：**
- **所有普通 SELECT 被 InnoDB 自动改造成锁定读**：隐式加上 `LOCK IN SHARE MODE`（S 锁）。
- 读写互斥：一个事务的范围查询加了 Next-Key Lock 的 S 锁后，其他事务无法在该范围内插入或修改 → **完全串行执行**。
- 相当于 MVCC 失效，全部靠锁，并发度最低、一致性最高。

---

## 四、总对照表（实现视角）

| 隔离级别 | ReadView 生成时机 | 快照读行为 | 当前读加锁 | 能解决的问题 |
|---|---|---|---|---|
| READ UNCOMMITTED | 不生成 | 直接读最新版本 | Record Lock（X） | 无（有脏读） |
| READ COMMITTED | **每条 SELECT** 生成 | 语句级快照 | Record Lock，Gap 禁用 | 脏读 |
| REPEATABLE READ | **事务首次 SELECT** 生成，后续复用 | 事务级快照 | **Next-Key Lock** | 脏读、不可重复读，基本解决幻读 |
| SERIALIZABLE | 不用 MVCC | SELECT 转 S 锁当前读 | S 锁 + Next-Key Lock，全表串行 | 全部解决 |

**核心区别一句话：RC 和 RR 的差别就在于 ReadView 是「语句级」还是「事务级」生成；RR 和 SERIALIZABLE 的差别就在于普通 SELECT 是否加锁。**

---

## 五、实操命令

```sql
-- 查看当前隔离级别（MySQL 8）
SELECT @@transaction_isolation;
SHOW VARIABLES LIKE 'transaction_isolation';

-- 设置会话级
SET SESSION TRANSACTION ISOLATION LEVEL READ COMMITTED;

-- 设置全局级（对新连接生效）
SET GLOBAL TRANSACTION ISOLATION LEVEL REPEATABLE READ;
```

配置文件永久生效（`my.cnf` / `my.ini`）：
```ini
[mysqld]
transaction-isolation = REPEATABLE-READ
```

---

## 六、面试高频追问

**Q1：为什么 MySQL 默认用 RR 而不用 RC？**
历史原因：早期 binlog 只有 STATEMENT 格式，RC 下"读已提交 + 不加 Gap Lock"会导致主库和从库执行顺序不同、数据不一致。RR 用 Next-Key Lock 保证了_statement 复制_的一致性。此外 RR 一致性更强，性能损失可接受。

**Q2：MVCC 在 RC 和 RR 下的本质区别？**
ReadView 生成时机不同：RC 每条 SELECT 生成（语句级），RR 事务首次快照读生成并复用（事务级）。

**Q3：幻读和不可重复读怎么区分？**
不可重复读针对同一行的 UPDATE/DELETE（值变了）；幻读针对范围的 INSERT（行数变了）。

**Q4：RR 下怎么彻底避免幻读？**
用当前读（`SELECT ... FOR UPDATE`）或 `START TRANSACTION WITH CONSISTENT SNAPSHOT`，让事务一开始就用 Next-Key Lock 锁住范围。

**Q5：undo log 除了 MVCC 还有什么用？**
事务回滚（ rollback 时用它恢复数据）。MVCC 是它的另一个用途。

---

## 七、一张图总结

```mermaid
flowchart TD
    A[事务发起 SELECT] --> B{隔离级别?}
    B -->|READ UNCOMMITTED| C[读最新版本<br/>不加 ReadView → 脏读]
    B -->|READ COMMITTED| D[每条 SELECT 生成 ReadView<br/>语句级快照 → 不可重复读]
    B -->|REPEATABLE READ| E[首次 SELECT 生成 ReadView 并复用<br/>事务级快照 + Next-Key Lock]
    B -->|SERIALIZABLE| F[SELECT 自动转 S 锁当前读<br/>Next-Key Lock 全串行]
    E --> G[快照读: MVCC 保证可重复读<br/>当前读: Next-Key Lock 防幻读]
```
