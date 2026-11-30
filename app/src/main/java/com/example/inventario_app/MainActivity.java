package com.example.inventario_app;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TableLayout;
import android.widget.TableRow;
import android.widget.TextView;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.google.android.material.chip.ChipGroup;
import com.google.android.material.floatingactionbutton.FloatingActionButton;
import com.google.android.material.snackbar.Snackbar;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

public class MainActivity extends AppCompatActivity {

    private static final String PREFS_NAME = "inventario_prefs";
    private static final String KEY_MATERIALES_JSON = "materiales_json";
    private static final String KEY_DATOS_INICIALES_CARGADOS = "datos_iniciales_cargados";
    private static final String KEY_SIGUIENTE_ID = "siguiente_id";
    private static final String KEY_DINERO_OBTENIDO_USO = "dinero_obtenido_uso";

    private final List<Material> todosLosMateriales = new ArrayList<>();
    private final List<Material> materialesMostrados = new ArrayList<>();
    private MaterialAdapter adapter;
    private int filtroActualId = R.id.chipTodos;
    private int siguienteId = 1;
    private double dineroObtenidoUso = 0.0;

    private ImageView ivPreviewActual;
    private String rutaFotoSeleccionadaActual;
    private ActivityResultLauncher<String> selectorImagenLauncher;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        registrarSelectorDeImagen();

        RecyclerView rvMateriales = findViewById(R.id.rvMateriales);
        rvMateriales.setLayoutManager(new LinearLayoutManager(this));

        cargarInventarioGuardado();
        aplicarFiltro(R.id.chipTodos);

        adapter = new MaterialAdapter(materialesMostrados, new MaterialAdapter.OnMaterialClickListener() {
            @Override
            public void onMaterialClick(Material material, int position) {
                mostrarDialogoEditarOEliminar(material);
            }

            @Override
            public void onRestarCantidad(Material material, int position) {
                if (material.getCantidad() > 0) {
                    material.setCantidad(material.getCantidad() - 1);
                    dineroObtenidoUso += material.getPrecio();
                    guardarInventario();
                    aplicarFiltro(filtroActualId);

                    if (material.estaAgotado()) {
                        avisoMaterialAgotado(material.getNombre());
                    }
                } else {
                    avisoMaterialAgotado(material.getNombre());
                }
            }

            @Override
            public void onSumarCantidad(Material material, int position) {
                material.setCantidad(material.getCantidad() + 1);
                guardarInventario();
                aplicarFiltro(filtroActualId);
            }
        });
        rvMateriales.setAdapter(adapter);

        ChipGroup chipGroup = findViewById(R.id.chipGroupFiltros);
        chipGroup.setOnCheckedStateChangeListener((group, checkedIds) -> {
            if (!checkedIds.isEmpty()) {
                aplicarFiltro(checkedIds.get(0));
            }
        });

        FloatingActionButton fabAgregar = findViewById(R.id.fabAgregar);
        fabAgregar.setOnClickListener(v -> mostrarDialogoAgregar());

        Button btnAbrirReporte = findViewById(R.id.btnAbrirReporte);
        btnAbrirReporte.setOnClickListener(v -> mostrarReporteEnTablas());
    }

    @Override
    protected void onPause() {
        super.onPause();
        guardarInventario();
    }

    private double calcularDineroDisponibleInventario() {
        double total = 0.0;
        for (Material m : todosLosMateriales) {
            total += m.getPrecio() * m.getCantidad();
        }
        return total;
    }

    private void mostrarReporteEnTablas() {
        double dineroInventario = calcularDineroDisponibleInventario();

        double totalFaltanteSurtir = 0.0;
        double subtotalAgotados = 0.0;
        double subtotalPorAgotarse = 0.0;
        double subtotalAmbosMinimo = 0.0;
        double subtotalSoloMaxNoMin = 0.0;

        List<Material> productosFaltantes = new ArrayList<>();
        List<Material> listaAgotados = new ArrayList<>();
        List<Material> listaPorAgotarse = new ArrayList<>();
        List<Material> listaAmbosMinimo = new ArrayList<>();
        List<Material> listaSoloMaxNoMin = new ArrayList<>();

        for (Material m : todosLosMateriales) {
            int faltan = m.getFaltanteRespectoMaximo();
            double costoResurtir = m.getCostoResurtir();

            if (faltan > 0) {
                totalFaltanteSurtir += costoResurtir;
                productosFaltantes.add(m);
            }

            if (m.estaAgotado()) {
                listaAgotados.add(m);
                subtotalAgotados += costoResurtir;
            }
            if (m.estaPorAgotarse()) {
                listaPorAgotarse.add(m);
                subtotalPorAgotarse += costoResurtir;
            }
            if (m.estaAgotadoOPorAgotarse()) {
                listaAmbosMinimo.add(m);
                subtotalAmbosMinimo += costoResurtir;
            }
            if (m.faltaRespectoMaximoSinEstarEnMinimo()) {
                listaSoloMaxNoMin.add(m);
                subtotalSoloMaxNoMin += costoResurtir;
            }
        }

        ScrollView scrollView = new ScrollView(this);
        LinearLayout contenedor = new LinearLayout(this);
        contenedor.setOrientation(LinearLayout.VERTICAL);
        contenedor.setPadding(32, 24, 32, 32);

        // 1. Tabla Resumen General
        contenedor.addView(crearTituloSeccion("RESUMEN GENERAL"));
        TableLayout tablaResumen = crearTablaBase();
        agregarFilaResumen(tablaResumen, "Total que falta surtir",
                String.format(Locale.getDefault(), "$%.2f", totalFaltanteSurtir), "#C62828");
        agregarFilaResumen(tablaResumen, "Total en inventario",
                String.format(Locale.getDefault(), "$%.2f", dineroInventario), "#2E7D32");
        agregarFilaResumen(tablaResumen, "Dinero obtenido por uso",
                String.format(Locale.getDefault(), "$%.2f", dineroObtenidoUso), "#1565C0");
        contenedor.addView(tablaResumen);

        // 2. Tabla Detalle de Productos Faltantes (respecto al máximo)
        contenedor.addView(crearTituloSeccion("DETALLE DE FALTANTES (RESPECTO AL MÁXIMO)"));
        TableLayout tablaDetalle = crearTablaBase();
        agregarEncabezadoDetalle(tablaDetalle);
        if (productosFaltantes.isEmpty()) {
            agregarFilaMensaje(tablaDetalle, "No hay productos faltantes respecto a su máximo.");
        } else {
            for (Material m : productosFaltantes) {
                agregarFilaDetalle(
                        tablaDetalle,
                        m.getNombre(),
                        m.getFaltanteRespectoMaximo() + " u.",
                        String.format(Locale.getDefault(), "$%.2f", m.getCostoResurtir())
                );
            }
        }
        contenedor.addView(tablaDetalle);

        // 3. Sección / Tabla: Productos Agotados
        contenedor.addView(crearSeccionSubtotal(
                "SUBTOTAL: PRODUCTOS AGOTADOS",
                listaAgotados,
                subtotalAgotados,
                "#FFEBEE",
                "#C62828"
        ));

        // 4. Sección / Tabla: Productos a Punto de Agotarse (Stock Bajo)
        contenedor.addView(crearSeccionSubtotal(
                "SUBTOTAL: A PUNTO DE AGOTARSE (STOCK BAJO)",
                listaPorAgotarse,
                subtotalPorAgotarse,
                "#FFF8E1",
                "#EF6C00"
        ));

        // 5. Sección / Tabla: Ambos (Agotados y por Agotarse respecto al Mínimo)
        contenedor.addView(crearSeccionSubtotal(
                "SUBTOTAL: AMBOS (AGOTADOS + POR AGOTARSE / MÍNIMO)",
                listaAmbosMinimo,
                subtotalAmbosMinimo,
                "#FCE4EC",
                "#AD1457"
        ));

        // 6. Sección / Tabla: Solo faltan respecto al máximo (arriba del mínimo)
        contenedor.addView(crearSeccionSubtotal(
                "SUBTOTAL: FALTAN AL MÁXIMO (ARRIBA DEL MÍNIMO)",
                listaSoloMaxNoMin,
                subtotalSoloMaxNoMin,
                "#E3F2FD",
                "#1565C0"
        ));

        scrollView.addView(contenedor);

        new AlertDialog.Builder(this)
                .setTitle("Reporte de Inventario y Resurtido")
                .setView(scrollView)
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Reiniciar dinero uso", (dialog, which) -> {
                    dineroObtenidoUso = 0.0;
                    guardarInventario();
                    Snackbar.make(findViewById(R.id.rvMateriales),
                            "Dinero obtenido por uso reiniciado", Snackbar.LENGTH_SHORT).show();
                })
                .show();
    }

    private TextView crearTituloSeccion(String titulo) {
        TextView tv = new TextView(this);
        tv.setText(titulo);
        tv.setTextColor(Color.parseColor("#37474F"));
        tv.setTextSize(14f);
        tv.setTypeface(null, Typeface.BOLD);
        tv.setPadding(0, 18, 0, 8);
        return tv;
    }

    private TableLayout crearTablaBase() {
        TableLayout table = new TableLayout(this);
        table.setStretchAllColumns(true);
        table.setBackgroundColor(Color.WHITE);
        return table;
    }

    private void agregarFilaResumen(TableLayout table, String concepto, String valor, String colorHex) {
        TableRow row = new TableRow(this);
        row.setPadding(12, 10, 12, 10);

        TextView tvConcepto = new TextView(this);
        tvConcepto.setText(concepto);
        tvConcepto.setTextColor(Color.parseColor("#37474F"));
        tvConcepto.setTextSize(13f);

        TextView tvValor = new TextView(this);
        tvValor.setText(valor);
        tvValor.setGravity(Gravity.END);
        tvValor.setTextColor(Color.parseColor(colorHex));
        tvValor.setTypeface(null, Typeface.BOLD);
        tvValor.setTextSize(13f);

        row.addView(tvConcepto);
        row.addView(tvValor);
        table.addView(row);
    }

    private void agregarEncabezadoDetalle(TableLayout table) {
        TableRow header = new TableRow(this);
        header.setBackgroundColor(Color.parseColor("#ECEFF1"));
        header.setPadding(10, 10, 10, 10);

        TextView h1 = new TextView(this);
        h1.setText("Producto");
        h1.setTypeface(null, Typeface.BOLD);
        h1.setTextColor(Color.parseColor("#37474F"));
        h1.setTextSize(12f);

        TextView h2 = new TextView(this);
        h2.setText("Faltan");
        h2.setGravity(Gravity.END);
        h2.setTypeface(null, Typeface.BOLD);
        h2.setTextColor(Color.parseColor("#37474F"));
        h2.setTextSize(12f);

        TextView h3 = new TextView(this);
        h3.setText("Costo");
        h3.setGravity(Gravity.END);
        h3.setTypeface(null, Typeface.BOLD);
        h3.setTextColor(Color.parseColor("#37474F"));
        h3.setTextSize(12f);

        header.addView(h1);
        header.addView(h2);
        header.addView(h3);
        table.addView(header);
    }

    private void agregarFilaDetalle(TableLayout table, String nombre, String faltan, String costo) {
        TableRow row = new TableRow(this);
        row.setPadding(10, 8, 10, 8);

        TextView c1 = new TextView(this);
        c1.setText(nombre);
        c1.setTextColor(Color.parseColor("#263238"));
        c1.setTextSize(12f);

        TextView c2 = new TextView(this);
        c2.setText(faltan);
        c2.setGravity(Gravity.END);
        c2.setTextColor(Color.parseColor("#455A64"));
        c2.setTextSize(12f);

        TextView c3 = new TextView(this);
        c3.setText(costo);
        c3.setGravity(Gravity.END);
        c3.setTypeface(null, Typeface.BOLD);
        c3.setTextColor(Color.parseColor("#37474F"));
        c3.setTextSize(12f);

        row.addView(c1);
        row.addView(c2);
        row.addView(c3);
        table.addView(row);
    }

    private void agregarFilaMensaje(TableLayout table, String mensaje) {
        TableRow row = new TableRow(this);
        row.setPadding(10, 10, 10, 10);
        TextView tv = new TextView(this);
        tv.setText(mensaje);
        tv.setTextColor(Color.parseColor("#616161"));
        tv.setTextSize(12f);
        row.addView(tv);
        table.addView(row);
    }

    private LinearLayout crearSeccionSubtotal(String titulo, List<Material> items, double subtotal,
                                              String fondoHex, String acentoHex) {
        LinearLayout caja = new LinearLayout(this);
        caja.setOrientation(LinearLayout.VERTICAL);
        caja.setBackgroundColor(Color.parseColor(fondoHex));
        caja.setPadding(12, 12, 12, 12);

        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
        );
        params.topMargin = 16;
        caja.setLayoutParams(params);

        TextView tvTitulo = new TextView(this);
        tvTitulo.setText(titulo);
        tvTitulo.setTextColor(Color.parseColor(acentoHex));
        tvTitulo.setTypeface(null, Typeface.BOLD);
        tvTitulo.setTextSize(13f);
        caja.addView(tvTitulo);

        if (items.isEmpty()) {
            TextView tvVacio = new TextView(this);
            tvVacio.setText("Sin productos en este grupo.");
            tvVacio.setTextColor(Color.parseColor("#616161"));
            tvVacio.setTextSize(12f);
            tvVacio.setPadding(0, 6, 0, 6);
            caja.addView(tvVacio);
        } else {
            for (Material m : items) {
                TextView tvItem = new TextView(this);
                tvItem.setText(String.format(Locale.getDefault(),
                        "• %s (actual: %d / máx: %d) -> faltan %d ($%.2f)",
                        m.getNombre(), m.getCantidad(), m.getStockMaximo(),
                        m.getFaltanteRespectoMaximo(), m.getCostoResurtir()));
                tvItem.setTextColor(Color.parseColor("#263238"));
                tvItem.setTextSize(12f);
                tvItem.setPadding(0, 4, 0, 2);
                caja.addView(tvItem);
            }
        }

        TextView tvSubtotal = new TextView(this);
        tvSubtotal.setText(String.format(Locale.getDefault(), "Subtotal a resurtir: $%.2f", subtotal));
        tvSubtotal.setTextColor(Color.parseColor(acentoHex));
        tvSubtotal.setTypeface(null, Typeface.BOLD);
        tvSubtotal.setTextSize(13f);
        tvSubtotal.setPadding(0, 8, 0, 0);
        caja.addView(tvSubtotal);

        return caja;
    }

    private void registrarSelectorDeImagen() {
        selectorImagenLauncher = registerForActivityResult(
                new ActivityResultContracts.GetContent(),
                uri -> {
                    if (uri != null) {
                        String rutaGuardada = copiarImagenAAlmacenamientoInterno(uri);
                        if (rutaGuardada != null) {
                            rutaFotoSeleccionadaActual = rutaGuardada;
                            if (ivPreviewActual != null) {
                                MaterialAdapter.mostrarFotoEnImageView(ivPreviewActual, rutaFotoSeleccionadaActual);
                            }
                        }
                    }
                }
        );
    }

    private String copiarImagenAAlmacenamientoInterno(Uri uri) {
        try (InputStream inputStream = getContentResolver().openInputStream(uri)) {
            if (inputStream == null) return null;

            Bitmap original = BitmapFactory.decodeStream(inputStream);
            if (original == null) return null;

            Bitmap optimizada = redimensionarSiNecesario(original, 1024);

            File carpetaFotos = new File(getFilesDir(), "fotos_materiales");
            if (!carpetaFotos.exists() && !carpetaFotos.mkdirs()) {
                return null;
            }

            File archivoDestino = new File(carpetaFotos, "mat_" + UUID.randomUUID() + ".jpg");
            try (FileOutputStream out = new FileOutputStream(archivoDestino)) {
                optimizada.compress(Bitmap.CompressFormat.JPEG, 85, out);
                out.flush();
            }

            return archivoDestino.getAbsolutePath();
        } catch (Exception e) {
            Snackbar.make(findViewById(R.id.rvMateriales),
                    "No se pudo cargar la fotografía", Snackbar.LENGTH_SHORT).show();
            return null;
        }
    }

    private Bitmap redimensionarSiNecesario(Bitmap bitmap, int maxDimension) {
        int width = bitmap.getWidth();
        int height = bitmap.getHeight();
        if (width <= maxDimension && height <= maxDimension) {
            return bitmap;
        }
        float escala = Math.min((float) maxDimension / width, (float) maxDimension / height);
        int nuevoAncho = Math.round(width * escala);
        int nuevoAlto = Math.round(height * escala);
        return Bitmap.createScaledBitmap(bitmap, nuevoAncho, nuevoAlto, true);
    }

    private void eliminarArchivoFotoSiExiste(String rutaImagen) {
        if (rutaImagen != null && !rutaImagen.isEmpty()) {
            File archivo = new File(rutaImagen);
            if (archivo.exists()) {
                //noinspection ResultOfMethodCallIgnored
                archivo.delete();
            }
        }
    }

    private void cargarInventarioGuardado() {
        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        boolean yaCargoIniciales = prefs.getBoolean(KEY_DATOS_INICIALES_CARGADOS, false);
        siguienteId = prefs.getInt(KEY_SIGUIENTE_ID, 1);
        dineroObtenidoUso = Double.longBitsToDouble(
                prefs.getLong(KEY_DINERO_OBTENIDO_USO, Double.doubleToLongBits(0.0))
        );

        todosLosMateriales.clear();

        if (!yaCargoIniciales) {
            todosLosMateriales.add(new Material(siguienteId++, "Tornillos M6", 1.50, 120, 20, 200, ""));
            todosLosMateriales.add(new Material(siguienteId++, "Varilla Corrugada 3/8", 145.00, 4, 5, 25, ""));
            todosLosMateriales.add(new Material(siguienteId++, "Cemento Gris 50kg", 210.00, 0, 10, 40, ""));
            prefs.edit().putBoolean(KEY_DATOS_INICIALES_CARGADOS, true).apply();
            guardarInventario();
            return;
        }

        String jsonStr = prefs.getString(KEY_MATERIALES_JSON, "[]");
        try {
            JSONArray array = new JSONArray(jsonStr);
            for (int i = 0; i < array.length(); i++) {
                JSONObject obj = array.getJSONObject(i);
                todosLosMateriales.add(Material.fromJson(obj));
            }
        } catch (JSONException e) {
            todosLosMateriales.clear();
        }
    }

    private void guardarInventario() {
        JSONArray array = new JSONArray();
        for (Material m : todosLosMateriales) {
            try {
                array.put(m.toJson());
            } catch (JSONException ignored) {
            }
        }

        SharedPreferences prefs = getSharedPreferences(PREFS_NAME, MODE_PRIVATE);
        prefs.edit()
                .putString(KEY_MATERIALES_JSON, array.toString())
                .putInt(KEY_SIGUIENTE_ID, siguienteId)
                .putLong(KEY_DINERO_OBTENIDO_USO, Double.doubleToRawLongBits(dineroObtenidoUso))
                .apply();
    }

    private void aplicarFiltro(int chipId) {
        filtroActualId = chipId;
        materialesMostrados.clear();

        for (Material m : todosLosMateriales) {
            if (chipId == R.id.chipAgotados) {
                if (m.estaAgotado()) materialesMostrados.add(m);
            } else if (chipId == R.id.chipBajoStock) {
                if (m.estaPorAgotarse()) materialesMostrados.add(m);
            } else {
                materialesMostrados.add(m);
            }
        }

        if (adapter != null) {
            adapter.notifyDataSetChanged();
        }
    }

    private void mostrarDialogoAgregar() {
        View vistaDialogo = LayoutInflater.from(this).inflate(R.layout.dialog_material, null);
        ImageView ivPreview = vistaDialogo.findViewById(R.id.ivPreviewFoto);
        Button btnFoto = vistaDialogo.findViewById(R.id.btnSeleccionarFoto);
        EditText etNombre = vistaDialogo.findViewById(R.id.etNombre);
        EditText etPrecio = vistaDialogo.findViewById(R.id.etPrecio);
        EditText etCantidad = vistaDialogo.findViewById(R.id.etCantidad);
        EditText etMin = vistaDialogo.findViewById(R.id.etStockMinimo);
        EditText etMax = vistaDialogo.findViewById(R.id.etStockMaximo);
        View layoutAjuste = vistaDialogo.findViewById(R.id.layoutAjusteRapido);
        if (layoutAjuste != null) {
            layoutAjuste.setVisibility(View.GONE);
        }

        etMin.setText("5");
        etMax.setText("20");

        rutaFotoSeleccionadaActual = "";
        ivPreviewActual = ivPreview;
        MaterialAdapter.mostrarFotoEnImageView(ivPreview, rutaFotoSeleccionadaActual);

        btnFoto.setOnClickListener(v -> selectorImagenLauncher.launch("image/*"));

        new AlertDialog.Builder(this)
                .setTitle("Nuevo Material")
                .setView(vistaDialogo)
                .setPositiveButton("Guardar", (dialog, which) -> {
                    String nombre = etNombre.getText().toString().trim();
                    if (TextUtils.isEmpty(nombre)) {
                        eliminarArchivoFotoSiExiste(rutaFotoSeleccionadaActual);
                        return;
                    }

                    double precio = parseDoubleSeguro(etPrecio.getText().toString());
                    int cantidad = Math.max(0, parseIntSeguro(etCantidad.getText().toString()));
                    int minimo = Math.max(0, parseIntSeguro(etMin.getText().toString()));
                    int maximo = Math.max(minimo, parseIntSeguro(etMax.getText().toString()));

                    Material nuevo = new Material(
                            siguienteId++,
                            nombre,
                            precio,
                            cantidad,
                            minimo,
                            maximo,
                            rutaFotoSeleccionadaActual
                    );
                    todosLosMateriales.add(nuevo);
                    guardarInventario();
                    aplicarFiltro(filtroActualId);

                    if (cantidad <= 0) {
                        avisoMaterialAgotado(nombre);
                    }
                })
                .setNegativeButton("Cancelar", (dialog, which) ->
                        eliminarArchivoFotoSiExiste(rutaFotoSeleccionadaActual))
                .show();
    }

    private void mostrarDialogoEditarOEliminar(Material material) {
        View vistaDialogo = LayoutInflater.from(this).inflate(R.layout.dialog_material, null);
        ImageView ivPreview = vistaDialogo.findViewById(R.id.ivPreviewFoto);
        Button btnFoto = vistaDialogo.findViewById(R.id.btnSeleccionarFoto);
        EditText etNombre = vistaDialogo.findViewById(R.id.etNombre);
        EditText etPrecio = vistaDialogo.findViewById(R.id.etPrecio);
        EditText etCantidad = vistaDialogo.findViewById(R.id.etCantidad);
        EditText etMin = vistaDialogo.findViewById(R.id.etStockMinimo);
        EditText etMax = vistaDialogo.findViewById(R.id.etStockMaximo);
        View layoutAjuste = vistaDialogo.findViewById(R.id.layoutAjusteRapido);
        EditText etCantidadAjuste = vistaDialogo.findViewById(R.id.etCantidadAjuste);
        Button btnAplicarSumar = vistaDialogo.findViewById(R.id.btnAplicarSumar);
        Button btnAplicarRestar = vistaDialogo.findViewById(R.id.btnAplicarRestar);

        if (layoutAjuste != null) {
            layoutAjuste.setVisibility(View.VISIBLE);
        }

        String rutaOriginal = material.getRutaImagen() != null ? material.getRutaImagen() : "";
        rutaFotoSeleccionadaActual = rutaOriginal;
        ivPreviewActual = ivPreview;
        MaterialAdapter.mostrarFotoEnImageView(ivPreview, rutaFotoSeleccionadaActual);

        if (!rutaOriginal.isEmpty()) {
            btnFoto.setText("Cambiar fotografía");
        }
        btnFoto.setOnClickListener(v -> selectorImagenLauncher.launch("image/*"));

        etNombre.setText(material.getNombre());
        etPrecio.setText(String.valueOf(material.getPrecio()));
        etCantidad.setText(String.valueOf(material.getCantidad()));
        etMin.setText(String.valueOf(material.getStockMinimo()));
        etMax.setText(String.valueOf(material.getStockMaximo()));

        btnAplicarSumar.setOnClickListener(v -> {
            int delta = Math.max(0, parseIntSeguro(etCantidadAjuste.getText().toString()));
            int actualEnCampo = Math.max(0, parseIntSeguro(etCantidad.getText().toString()));
            etCantidad.setText(String.valueOf(actualEnCampo + delta));
            etCantidadAjuste.setText("");
        });

        btnAplicarRestar.setOnClickListener(v -> {
            int delta = Math.max(0, parseIntSeguro(etCantidadAjuste.getText().toString()));
            int actualEnCampo = Math.max(0, parseIntSeguro(etCantidad.getText().toString()));
            etCantidad.setText(String.valueOf(Math.max(0, actualEnCampo - delta)));
            etCantidadAjuste.setText("");
        });

        new AlertDialog.Builder(this)
                .setTitle("Modificar Material")
                .setView(vistaDialogo)
                .setPositiveButton("Guardar cambios", (dialog, which) -> {
                    String nombre = etNombre.getText().toString().trim();
                    if (TextUtils.isEmpty(nombre)) return;

                    double precio = parseDoubleSeguro(etPrecio.getText().toString());
                    int cantidadAnterior = material.getCantidad();
                    int cantidadNueva = Math.max(0, parseIntSeguro(etCantidad.getText().toString()));
                    int minimo = Math.max(0, parseIntSeguro(etMin.getText().toString()));
                    int maximo = Math.max(minimo, parseIntSeguro(etMax.getText().toString()));

                    if (cantidadNueva < cantidadAnterior) {
                        int diferencia = cantidadAnterior - cantidadNueva;
                        dineroObtenidoUso += diferencia * precio;
                    }

                    if (!rutaOriginal.equals(rutaFotoSeleccionadaActual)) {
                        eliminarArchivoFotoSiExiste(rutaOriginal);
                    }

                    material.setNombre(nombre);
                    material.setPrecio(precio);
                    material.setCantidad(cantidadNueva);
                    material.setStockMinimo(minimo);
                    material.setStockMaximo(maximo);
                    material.setRutaImagen(rutaFotoSeleccionadaActual);

                    guardarInventario();
                    aplicarFiltro(filtroActualId);

                    if (cantidadNueva <= 0) {
                        avisoMaterialAgotado(nombre);
                    }
                })
                .setNeutralButton("Eliminar", (dialog, which) -> {
                    if (!rutaOriginal.equals(rutaFotoSeleccionadaActual)) {
                        eliminarArchivoFotoSiExiste(rutaFotoSeleccionadaActual);
                    }
                    eliminarArchivoFotoSiExiste(material.getRutaImagen());
                    todosLosMateriales.remove(material);
                    guardarInventario();
                    aplicarFiltro(filtroActualId);
                    Snackbar.make(findViewById(R.id.rvMateriales),
                            "Se eliminó: " + material.getNombre(), Snackbar.LENGTH_SHORT).show();
                })
                .setNegativeButton("Cancelar", (dialog, which) -> {
                    if (!rutaOriginal.equals(rutaFotoSeleccionadaActual)) {
                        eliminarArchivoFotoSiExiste(rutaFotoSeleccionadaActual);
                    }
                })
                .show();
    }

    private void avisoMaterialAgotado(String nombreMaterial) {
        Snackbar.make(findViewById(R.id.rvMateriales),
                "¡Atención! Se acabó el material: " + nombreMaterial,
                Snackbar.LENGTH_LONG).show();
    }

    private double parseDoubleSeguro(String texto) {
        try {
            return TextUtils.isEmpty(texto) ? 0.0 : Double.parseDouble(texto);
        } catch (NumberFormatException e) {
            return 0.0;
        }
    }

    private int parseIntSeguro(String texto) {
        try {
            return TextUtils.isEmpty(texto) ? 0 : Integer.parseInt(texto);
        } catch (NumberFormatException e) {
            return 0;
        }
    }
}