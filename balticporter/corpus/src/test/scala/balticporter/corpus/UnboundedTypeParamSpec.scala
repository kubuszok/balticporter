package balticporter.corpus

import balticporter.emit.TirEmitter
import balticporter.frontend.spoon.SpoonTir
import balticporter.tir.Pipeline

import java.nio.file.{ Files, Path }

/** A java type parameter left at its implicit `extends Object` bound is emitted unbounded, so a scala caller may instantiate it at a value type (`Box[Int]`). Every body that relied on the reference
  * bound — `null` at a `T` slot, a `T` at an `Object` slot, identity, a monitor, a generic array — is compiled under `-Werror` together with such a caller and run.
  */
class UnboundedTypeParamSpec extends munit.FunSuite:

  private val src =
    """package demo;
      |import java.util.*;
      |public class Box<T> {
      |  private T value;
      |  private T other = null;
      |  private T[] items;
      |  public Box() { items = (T[]) new Object[4]; }
      |  public void set(T v) { value = v; items[0] = v; }
      |  public T get() { return value; }
      |  public T cleared() { T old = value; value = null; other = old; return old; }
      |  public boolean same(T v) { return value == v; }
      |  public boolean differs(T v) { return v != value; }
      |  public Object asObject() { return value; }
      |  public String show() { Object o = value; return String.valueOf(o); }
      |  public String viaObject() { return String.valueOf(value); }
      |  public List<T> asList() { List<T> l = new ArrayList<>(); l.add(value); return l; }
      |  public T firstItem() { return items[0]; }
      |  public void lockOn(T t) { synchronized (t) { value = t; } }
      |  public boolean in(Collection<? super T> c) { return c.contains(value); }
      |  public static <E> E pick(E a, E b) { return a != null ? a : b; }
      |  public static <E> Box<E> of(E e) { Box<E> b = new Box<>(); b.set(e); return b; }
      |  public static <E> E none() { return null; }
      |}
      |class Bag<E> extends AbstractList<E> {
      |  private Object[] data = new Object[4];
      |  private int n;
      |  public E get(int i) { return (E) data[i]; }
      |  public int size() { return n; }
      |  public void put(E e) { data[n++] = e; }
      |  public <T> T[] toArray(T[] a) { for (int i = 0; i < n && i < a.length; i++) a[i] = (T) data[i]; return a; }
      |  public Object[] snapshot() { Object[] r = new Object[n]; for (int i = 0; i < n; i++) r[i] = get(i); return r; }
      |  public void wake(E e) { synchronized (e) { e.notifyAll(); } }
      |}
      |class Base {
      |  protected final HashMap<Key<?>, Object> map = new HashMap<>();
      |}
      |class Key<T> {
      |  T dflt;
      |  Key(T d) { dflt = d; }
      |  T get(Base b) { return dflt; }
      |}
      |class Store extends Base {
      |  public <T> void set(Key<T> k, T v) { map.put(k, v); }
      |  public void copy(Key<?> k) { map.put(k, k.get(this)); }
      |  public int size() { return map.size(); }
      |}
      |class Ring<E> implements Iterable<E> {
      |  final List<E> xs = new ArrayList<>();
      |  public Iterator<E> iterator() { return xs.iterator(); }
      |  public int nulls() { int c = 0; for (Object o : this) if (o == null) c++; return c; }
      |}
      |class Data<T> {
      |  public T value;
      |  public static interface Configurable<T> {
      |    public void save(Data<T> d);
      |  }
      |}
      |class Part implements Data.Configurable {
      |  public void save(Data d) { d.value = "part"; }
      |}
      |class Whole implements Data.Configurable {
      |  Part part = new Part();
      |  public void save(Data d) { part.save(d); }
      |}
      |class Slots<N> {
      |  final HashMap<String, Object> data = new HashMap<>();
      |  static class Host<KK, VV> { Object last; void add(KK k, Object o) { last = o; } }
      |  public <T> T set(String key, T v) { data.put(key, v); return v; }
      |  public <K, V> Object pair(Map.Entry<K, V> e, Host<K, V> h) { h.add(e.getKey(), e.getValue()); return h.last; }
      |  public <R> R first(N n, java.util.function.BiFunction<N, N, R> f) {
      |    Object[] value = { null };
      |    Runnable r = () -> value[0] = f.apply(n, n);
      |    r.run();
      |    return (R) value[0];
      |  }
      |}
      |""".stripMargin

  /** a scala caller at a VALUE type — what the reference ports write and a `T <: Object` bound refuses */
  private val user =
    """package demo
      |object UseBox {
      |  def run(): String = {
      |    val b = new Box[Int]()
      |    b.set(7)
      |    val s = Box.of[Int](3)
      |    val l = Box.of[Long](5L)
      |    val parts = List[Any](b.get() + 1, b.same(7), b.differs(7), s.get(), Box.pick[Int](1, 2), b.firstItem(), b.asList().get(0), b.show(), l.get() * 2L)
      |    val old = b.cleared()
      |    val unboxed: Int = b.get()
      |    parts.mkString(",") + ";" + old + "," + b.asObject() + "," + unboxed
      |  }
      |  def refs(): String = {
      |    val b = Box.of[String]("x")
      |    b.lockOn("y")
      |    val none: String = Box.none[String]()
      |    val bag = new Bag[Int]()
      |    bag.put(4); bag.put(5)
      |    bag.wake(Integer.valueOf(9).asInstanceOf[Int])
      |    val snap = bag.snapshot().mkString("/")
      |    val d = new Data[AnyRef]()
      |    new Whole().save(d.asInstanceOf[Data[Object]])
      |    val slots = new Slots[Int]()
      |    slots.set[Int]("k", 4)
      |    val paired = slots.pair[String, Int](java.util.Map.entry("a", 6), new Slots.Host[String, Int]())
      |    val sum = slots.first[Int](20, (a: Int, b: Int) => a + b)
      |    val more = d.value.toString + "," + slots.data.get("k") + "," + paired + "," + sum + "," + { val st = new Store(); st.set[Int](new Key[Int](1), 2); st.copy(new Key[Int](3)); st.size() } + "," + { val ring = new Ring[Int](); ring.xs.add(1); ring.nulls() }
      |    b.get() + "," + b.same("y") + "," + b.viaObject() + "," + none + "," + Box.pick[String](null, "z") + "," + snap + ";" + more
      |  }
      |}
      |""".stripMargin

  private lazy val emitted: List[String] =
    val p  = Pipeline.run(SpoonTir.fromSource(src), Nil)
    val em = new TirEmitter(p)
    p.units.map(em.emitUnit)

  private lazy val compiled: Path =
    val dir   = Files.createTempDirectory("unbounded-tp-src")
    val files = (user :: emitted).zipWithIndex.map { (text, n) =>
      val f = dir.resolve(s"U$n.scala"); Files.writeString(f, text); f.toString
    }
    val out    = Files.createTempDirectory("unbounded-tp-out")
    val stdlib = List(classOf[scala.Option[?]], classOf[scala.deriving.Mirror]).map(c => Path.of(c.getProtectionDomain.getCodeSource.getLocation.toURI).toString).distinct
    val args   = "-Werror" :: "-classpath" :: stdlib.mkString(java.io.File.pathSeparator) :: "-d" :: out.toString :: files
    val rep    = dotty.tools.dotc.Main.process(args.toArray)
    assert(
      !rep.hasErrors,
      s"the emission does not compile:\n${rep.allErrors.map(_.msg.message).mkString("\n")}\n${emitted.mkString("\n")}"
    )
    out

  private def call(m: String): String =
    val loader = new java.net.URLClassLoader(Array(compiled.toUri.toURL), getClass.getClassLoader)
    loader.loadClass("demo.UseBox").getMethod(m).invoke(null).asInstanceOf[String]

  test("java's implicit bound is emitted as no bound, on a class and on a method") {
    val all = emitted.mkString("\n")
    assert(clue(all).contains("class Box[T]"))
    assert(all.contains("def pick[E](a: E, b: E): E"), all)
    assert(all.contains("class Bag[E] private[demo] () extends java.util.AbstractList[E]"), all)
  }

  test("an override of a CLASS FILE's generic method keeps the class file's `Object` bound — the one bound left") {
    val all = emitted.mkString("\n")
    assert(clue(all).contains("override def toArray[T <: java.lang.Object](a: scala.Array[T]): scala.Array[T]"))
    assertEquals(all.linesIterator.count(_.contains("<: java.lang.Object")), 1, all)
  }

  test("a RAW implementation of a source generic interface reads `Object`, and its override's formal with it") {
    val all = emitted.mkString("\n")
    assert(clue(all).contains("extends demo.Data.Configurable[java.lang.Object]"))
    assert(all.contains("override def save(d: demo.Data[java.lang.Object]): scala.Unit"), all)
    assert(!all.contains("d: demo.Data[T]"), all)
  }

  test("each body the reference bound carried is cast to `AnyRef`/`Object` where it meets one") {
    val all = emitted.mkString("\n")
    assert(clue(all).contains("this.value.asInstanceOf[scala.AnyRef] eq v.asInstanceOf[scala.AnyRef]"))
    assert(all.contains("t.asInstanceOf[scala.AnyRef].synchronized"), all)
    assert(all.contains("e.asInstanceOf[scala.AnyRef].notifyAll()"), all)
    assert(all.contains("r(i) = this.get(i).asInstanceOf[java.lang.Object]"), all)
    assert(all.contains("this.value = null.asInstanceOf[T]"), all)
    // a formal the RECEIVER fills with `Object` (`HashMap<Key<?>, Object>.put`'s `V`), read as filled
    assert(all.contains("map.put(k, v.asInstanceOf[java.lang.Object])"), all)
    assert(all.contains("map.put(k, k.get(this).asInstanceOf[java.lang.Object])"), all)
  }

  test("a value-type instantiation runs with java's answers: identity on the box, null read back as the default") {
    // `same(7)`: java compares the two `Integer`s 7 by identity, both from the cache; `cleared()`
    // stores null, which `asObject()` answers as java does and a scala `Int` reads as 0
    assertEquals(call("run"), "8,true,false,3,1,7,7,7,10;7,null,0")
  }

  test("a reference instantiation keeps every reference answer: null, identity, the monitor") {
    assertEquals(call("refs"), "y,true,y,null,z,4/5;part,4,6,40,2,0")
  }
