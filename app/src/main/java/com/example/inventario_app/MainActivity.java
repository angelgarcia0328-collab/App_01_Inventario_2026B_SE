package com.example.inventario_app;

import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.net.Uri;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ScrollView;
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
import java.util.Collections;
import java.util.Comparator;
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

    private static class RecomendacionCompra {
        Material material;
        double ritmoPorHora;
        double puntajeProbabilidad;
        int cantidadComprar;
        double costoCompra;
        String motivo;
    }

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
                    material.registrarSalida(1);
                    dineroObtenidoUso += material.getPrecio();
                    guardarInventario();
                    aplicarFiltro(filtroActualId);

                    if (material.getCantidad() <= 0) {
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
        btnAbrirReporte.setOnClickListener(v -> mostrarHojaReporteProbabilistico());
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

    private void mostrarHojaReporteProbabilistico() {
        double dineroInventario = calcularDineroDisponibleInventario();
        long ahora = System.currentTimeMillis();

        List<RecomendacionCompra> recomendaciones = new ArrayList<>();
        double sumaPuntajes = 0.0;

        for (Material m : todosLosMateriales) {
            long transcurridoMs = Math.max(1L, ahora - m.getFechaCreacionMillis());
            double horasTranscurridas = transcurridoMs / (1000.0 * 60.0 * 60.0);
            // Evitamos divisiones diminutas cuando se acaba de agregar el producto
            double baseHoras = Math.max(1.0, horasTranscurridas);
            double ritmoHora = m.getTotalConsumido() / baseHoras;

            boolean agotado = m.getCantidad() <= 0;
            boolean bajoStock = !agotado && m.getCantidad() <= m.getStockMinimo();

            // Puntaje probabilístico: mayor si se consume rápido, si está agotado o en stock bajo
            double puntaje = (ritmoHora * 10.0) + (m.getTotalConsumido() * 0.35);
            if (agotado) {
                puntaje += 8.0;
            } else if (bajoStock) {
                puntaje += 4.0;
            }

            // Si no tiene consumo ni falta de stock, su probabilidad de reposición inmediata es baja
            if (puntaje <= 0.1 && !agotado && !bajoStock) {
                continue;
            }

            RecomendacionCompra rec = new RecomendacionCompra();
            rec.material = m;
            rec.ritmoPorHora = ritmoHora;
            rec.puntajeProbabilidad = puntaje;
            recomendaciones.add(rec);
            sumaPuntajes += puntaje;
        }

        // Ordenar de mayor a menor prioridad/probabilidad de compra
        Collections.sort(recomendaciones, new Comparator<RecomendacionCompra>() {
            @Override
            public int compare(RecomendacionCompra a, RecomendacionCompra b) {
                return Double.compare(b.puntajeProbabilidad, a.puntajeProbabilidad);
            }
        });

        double totalReabastecer = 0.0;
        for (RecomendacionCompra rec : recomendaciones) {
            double probRelativa = sumaPuntajes > 0 ? (rec.puntajeProbabilidad / sumaPuntajes) : 0.0;

            // Mayor ritmo de consumo o agotamiento -> mayor cantidad sugerida a comprar
            int baseObjetivo = Math.max(rec.material.getStockMinimo() * 2, 10);
            int extraPorRitmo = (int) Math.round(rec.ritmoPorHora * 24.0) + (int) Math.round(probRelativa * 20.0);
            int faltanteActual = Math.max(0, baseObjetivo - rec.material.getCantidad());
            int sugerido = Math.max(1, faltanteActual + extraPorRitmo);

            rec.cantidadComprar = sugerido;
            rec.costoCompra = sugerido * rec.material.getPrecio();
            totalReabastecer += rec.costoCompra;

            if (rec.material.getCantidad() <= 0) {
                rec.motivo = String.format(Locale.getDefault(),
                        "Se agotó (consumo total: %d, ritmo %.2f/h). Prob. reposición: %.0f%%. Comprar %d por su alta prioridad/rapidez de salida.",
                        rec.material.getTotalConsumido(), rec.ritmoPorHora, probRelativa * 100.0, sugerido);
            } else if (rec.ritmoPorHora >= 0.5 || rec.material.getTotalConsumido() >= 5) {
                rec.motivo = String.format(Locale.getDefault(),
                        "Se acabaron muy rápido (ritmo %.2f/h, %d salidas). Prob. reposición: %.0f%%. Por eso conviene comprar %d unidades.",
                        rec.ritmoPorHora, rec.material.getTotalConsumido(), probRelativa * 100.0, sugerido);
            } else {
                rec.motivo = String.format(Locale.getDefault(),
                        "Stock bajo o tendencia de consumo (%d salidas). Prob. reposición: %.0f%%. Reabastecer %d unidades.",
                        rec.material.getTotalConsumido(), probRelativa * 100.0, sugerido);
            }
        }

        double diferenciaContraDineroObtenido = dineroObtenidoUso - totalReabastecer;

        StringBuilder sb = new StringBuilder();
        sb.append("=== HOJA DE CUENTAS Y FLUJO ===\n");
        sb.append(String.format(Locale.getDefault(), "• Dinero disponible en inventario: $%.2f\n", dineroInventario));
        sb.append(String.format(Locale.getDefault(), "• Dinero obtenido por uso/salidas: $%.2f\n", dineroObtenidoUso));
        sb.append(String.format(Locale.getDefault(), "• Total estimado para reabastecer: $%.2f\n", totalReabastecer));
        if (diferenciaContraDineroObtenido >= 0) {
            sb.append(String.format(Locale.getDefault(), "• Saldo tras reabastecer con lo obtenido: +$%.2f\n\n", diferenciaContraDineroObtenido));
        } else {
            sb.append(String.format(Locale.getDefault(), "• Faltante respecto a lo obtenido: -$%.2f\n\n", Math.abs(diferenciaContraDineroObtenido)));
        }

        sb.append("=== REPORTE PROBABILÍSTICO DE COMPRA ===\n");
        if (recomendaciones.isEmpty()) {
            sb.append("Aún no hay suficientes salidas o productos en stock bajo/agotado para proyectar compras.\n");
        } else {
            for (RecomendacionCompra rec : recomendaciones) {
                sb.append("▪ ").append(rec.material.getNombre())
                        .append(" (Stock actual: ").append(rec.material.getCantidad()).append(")\n");
                sb.append("  Comprar: ").append(rec.cantidadComprar)
                        .append(String.format(Locale.getDefault(), " u. ($%.2f)\n", rec.costoCompra));
                sb.append("  Por qué: ").append(rec.motivo).append("\n\n");
            }
        }

        ScrollView scrollView = new ScrollView(this);
        TextView tvReporte = new TextView(this);
        tvReporte.setText(sb.toString());
        tvReporte.setPadding(45, 30, 45, 20);
        tvReporte.setTextSize(14f);
        scrollView.addView(tvReporte);

        new AlertDialog.Builder(this)
                .setTitle("Reporte Probabilístico y Cuentas")
                .setView(scrollView)
                .setPositiveButton("Cerrar", null)
                .setNeutralButton("Reiniciar contador uso ($)", (dialog, which) -> {
                    dineroObtenidoUso = 0.0;
                    guardarInventario();
                    Snackbar.make(findViewById(R.id.rvMateriales),
                            "Contador de dinero obtenido reiniciado", Snackbar.LENGTH_SHORT).show();
                })
                .show();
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
        dineroObtenidoUso = Double.longBitsToDouble(prefs.getLong(KEY_DINERO_OBTENIDO_USO, Double.doubleToLongBits(0.0)));

        todosLosMateriales.clear();

        if (!yaCargoIniciales) {
            long ahora = System.currentTimeMillis();
            todosLosMateriales.add(new Material(siguienteId++, "Tornillos M6", 1.50, 120, 20, "", ahora, 0));
            todosLosMateriales.add(new Material(siguienteId++, "Varilla Corrugada 3/8", 145.00, 4, 5, "", ahora, 0));
            todosLosMateriales.add(new Material(siguienteId++, "Cemento Gris 50kg", 210.00, 0, 10, "", ahora, 0));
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
                if (m.getCantidad() <= 0) materialesMostrados.add(m);
            } else if (chipId == R.id.chipBajoStock) {
                if (m.getCantidad() > 0 && m.getCantidad() <= m.getStockMinimo()) {
                    materialesMostrados.add(m);
                }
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
                    int cantidad = parseIntSeguro(etCantidad.getText().toString());

                    Material nuevo = new Material(
                            siguienteId++,
                            nombre,
                            precio,
                            cantidad,
                            5,
                            rutaFotoSeleccionadaActual,
                            System.currentTimeMillis(),
                            0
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

        new AlertDialog.Builder(this)
                .setTitle("Modificar Material")
                .setView(vistaDialogo)
                .setPositiveButton("Guardar cambios", (dialog, which) -> {
                    String nombre = etNombre.getText().toString().trim();
                    if (TextUtils.isEmpty(nombre)) return;

                    double precio = parseDoubleSeguro(etPrecio.getText().toString());
                    int cantidadAnterior = material.getCantidad();
                    int cantidadNueva = Math.max(0, parseIntSeguro(etCantidad.getText().toString()));

                    if (cantidadNueva < cantidadAnterior) {
                        int diferencia = cantidadAnterior - cantidadNueva;
                        material.registrarSalida(diferencia);
                        dineroObtenidoUso += diferencia * precio;
                    }

                    if (!rutaOriginal.equals(rutaFotoSeleccionadaActual)) {
                        eliminarArchivoFotoSiExiste(rutaOriginal);
                    }

                    material.setNombre(nombre);
                    material.setPrecio(precio);
                    material.setCantidad(cantidadNueva);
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